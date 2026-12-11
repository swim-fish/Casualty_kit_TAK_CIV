package io.github.vipersq.casualtykit.atak;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import com.atakmap.android.cot.CotMapComponent;
import com.atakmap.android.importexport.CotEventFactory;
import com.atakmap.android.ipc.AtakBroadcast;
import com.atakmap.android.maps.MapEvent;
import com.atakmap.android.maps.MapEventDispatcher;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapView;
import com.atakmap.android.maps.Marker;
import com.atakmap.android.maps.PointMapItem;
import com.atakmap.comms.CommsMapComponent;
import com.atakmap.comms.CotServiceRemote;
import com.atakmap.coremap.conversions.CoordinateFormat;
import com.atakmap.coremap.conversions.CoordinateFormatUtilities;
import com.atakmap.coremap.cot.event.CotEvent;
import com.atakmap.coremap.filesystem.FileSystemUtils;
import com.atakmap.coremap.io.IOProviderFactory;
import com.atakmap.coremap.log.Log;
import com.atakmap.coremap.maps.assets.Icon;
import com.atakmap.coremap.maps.coords.GeoPoint;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.CasualtyStore;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.NineLine;
import io.github.vipersq.casualtykit.core.Vitals;
import io.github.vipersq.casualtykit.core.VitalsAlerts;

/** Glue between the platform-neutral core and ATAK: storage, map markers and the network. */
class Repo implements CotServiceRemote.CotEventListener {
    private static final String TAG = "CasualtyKit";
    /** Cards stay on other devices' maps for a day without a refresh. */
    static final long STALE_MS = 24L * 60 * 60 * 1000;

    final CasualtyStore store = new CasualtyStore();
    final VitalsAlerts alerts = new VitalsAlerts();
    /** Resolved in {@link #start()} so the class can be constructed without a running ATAK. */
    private File dir;
    /** Set by the UI; called on the UI thread when a record arrives from the network. */
    Runnable onRemoteChange;
    /** Set by the plugin; called on the UI thread whenever the set of cards changes, e.g. to recolour the tool icon. */
    Runnable onAnyChange;
    /** Set by the UI; called on the UI thread when a 9-line request appears, changes or goes away on the map. */
    Runnable onRequestsChange;
    private final Runnable requestsChanged = new Runnable() {
        @Override public void run() { if (onRequestsChange != null) onRequestsChange.run(); }
    };
    private boolean started;
    private static final String META_ICON = "casualtykit_icon";
    /** Gives our markers their status icon whenever ATAK adds or refreshes them (also after a restart). */
    private final MapEventDispatcher.MapEventDispatchListener iconListener = new MapEventDispatcher.MapEventDispatchListener() {
        @Override public void onMapEvent(MapEvent event) {
            try {
                MapItem item = event.getItem();
                if (item == null) return;
                if (CotCodec.TYPE_NINE_LINE.equals(item.getType())) {
                    // Several events can arrive for one change; refresh the screen once.
                    MapView mv = MapView.getMapView();
                    mv.removeCallbacks(requestsChanged);
                    mv.postDelayed(requestsChanged, 300);
                } else {
                    // ATAK imports card events as spot markers itself and then skips the CoT
                    // listeners, so a card from another device only shows up here.
                    if (!MapEvent.ITEM_REMOVED.equals(event.getType())) acceptFromMarker(item);
                    applyIcon(item, false);
                }
            } catch (Exception e) {
                Log.e(TAG, "could not set marker icon", e);
            }
        }
    };

    void start() {
        if (started) return;
        started = true;
        dir = FileSystemUtils.getItem("tools/casualtykit");
        try {
            if (!IOProviderFactory.exists(dir)) IOProviderFactory.mkdirs(dir);
            File[] files = IOProviderFactory.listFiles(dir);
            if (files != null) {
                for (File f : files) {
                    if (!f.getName().endsWith(".cot")) continue;
                    Casualty c = CotCodec.casualtyFromCot(read(f));
                    if (c != null) store.mergeRemote(c);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "could not load saved casualties", e);
        }
        CommsMapComponent.getInstance().addOnCotEventListener(this);
        MapEventDispatcher med = MapView.getMapView().getMapEventDispatcher();
        med.addMapEventListener(MapEvent.ITEM_ADDED, iconListener);
        med.addMapEventListener(MapEvent.ITEM_REFRESH, iconListener);
        med.addMapEventListener(MapEvent.ITEM_REMOVED, iconListener);
        for (Casualty c : store.sorted()) refreshIcon(c.uid);
        changed();
    }

    /** Run {@link #onAnyChange} on the UI thread. */
    private void changed() {
        final Runnable r = onAnyChange;
        if (r != null) MapView.getMapView().post(r);
    }

    void stop() {
        if (!started) return;
        started = false;
        CommsMapComponent.getInstance().removeOnCotEventListener(this);
        MapEventDispatcher med = MapView.getMapView().getMapEventDispatcher();
        med.removeMapEventListener(MapEvent.ITEM_ADDED, iconListener);
        med.removeMapEventListener(MapEvent.ITEM_REFRESH, iconListener);
        med.removeMapEventListener(MapEvent.ITEM_REMOVED, iconListener);
        // Nothing posted earlier may reach the UI of a stopped plugin.
        MapView.getMapView().removeCallbacks(requestsChanged);
    }

    /** Casualty markers carry our UID prefix; 9-line markers keep the stock CASEVAC icon. */
    private static boolean isCasualtyUid(String uid) {
        return uid != null && uid.startsWith("CASKIT-") && !uid.startsWith("CASKIT-9L-");
    }

    private void applyIcon(MapItem item, boolean force) {
        if (!(item instanceof Marker) || !isCasualtyUid(item.getUID())) return;
        Casualty c = store.get(item.getUID());
        if (c == null) return;
        String key = MarkerIcons.key(c);
        if (!force && key.equals(item.getMetaString(META_ICON, ""))) return;
        Marker m = (Marker) item;
        // Stop ATAK from replacing the icon with the plain spot-marker dot.
        m.setMetaBoolean("adapt_marker_icon", false);
        m.setIcon(new Icon.Builder().setImageUri(Icon.STATE_DEFAULT, MarkerIcons.uri(c))
                .setSize(MarkerIcons.DISPLAY, MarkerIcons.DISPLAY).build());
        m.setMetaString(META_ICON, key);
    }

    /**
     * Re-apply the icon after a card was saved or received. ATAK builds the marker from the CoT
     * shortly after dispatch and may reset the icon while doing so, hence the two delayed passes.
     */
    private void refreshIcon(final String uid) {
        final MapView mv = MapView.getMapView();
        Runnable r = new Runnable() {
            @Override public void run() {
                try {
                    MapItem mi = mv.getRootGroup().deepFindUID(uid);
                    if (mi != null) applyIcon(mi, true);
                } catch (Exception e) {
                    Log.e(TAG, "could not refresh marker icon", e);
                }
            }
        };
        mv.postDelayed(r, 400);
        mv.postDelayed(r, 2500);
    }

    String callsign() {
        MapView mv = MapView.getMapView();
        String cs = mv == null ? null : mv.getDeviceCallsign();
        return cs == null ? "" : cs;
    }

    /** Own position if there is a fix, otherwise the centre of the map, as {lat, lon}. */
    double[] here(boolean preferSelf) {
        MapView mv = MapView.getMapView();
        GeoPoint p = null;
        if (preferSelf) {
            Marker self = mv.getSelfMarker();
            GeoPoint sp = self == null ? null : self.getPoint();
            if (sp != null && sp.isValid() && !(sp.getLatitude() == 0 && sp.getLongitude() == 0)) p = sp;
        }
        if (p == null) p = mv.getCenterPoint().get();
        return new double[] { p.getLatitude(), p.getLongitude() };
    }

    String mgrs(double lat, double lon) {
        try {
            return CoordinateFormatUtilities.formatToString(new GeoPoint(lat, lon), CoordinateFormat.MGRS);
        } catch (Exception e) {
            return "";
        }
    }

    /** If the user dragged the marker on the map, take the new position before saving. */
    private void pullPointFromMap(Casualty c) {
        MapItem mi = MapView.getMapView().getRootGroup().deepFindUID(c.uid);
        if (mi instanceof PointMapItem) {
            GeoPoint p = ((PointMapItem) mi).getPoint();
            if (p != null && p.isValid()) { c.lat = p.getLatitude(); c.lon = p.getLongitude(); }
        }
    }

    /** Save an edited card, update its marker and optionally send it to the team. Returns false if sending failed. */
    boolean save(Casualty c, boolean send) {
        if (store.get(c.uid) != null) pullPointFromMap(c);
        c.touch(System.currentTimeMillis(), callsign());
        store.putLocal(c);
        String xml = CotCodec.toCot(c, System.currentTimeMillis(), STALE_MS);
        write(new File(dir, safe(c.uid) + ".cot"), xml);
        boolean ok = publish(xml, send);
        refreshIcon(c.uid);
        changed();
        return ok;
    }

    /** Remove a card from this device and take its marker off the map. Other devices keep their copy. */
    void delete(String uid) {
        forget(uid);
        changed();
    }

    /**
     * Remove every card of one incident, or every card when {@code incident} is null, from this
     * device only, as {@link #delete} does for one card. 9-line requests on the map are kept.
     * Returns how many cards were removed.
     */
    int deleteIncident(String incident) {
        int n = 0;
        for (Casualty c : store.sorted()) {
            if (incident != null && !incident.equals(c.incident)) continue;
            forget(c.uid);
            n++;
        }
        if (n > 0) changed();
        return n;
    }

    private void forget(String uid) {
        store.remove(uid);
        try {
            File f = new File(dir, safe(uid) + ".cot");
            if (IOProviderFactory.exists(f)) IOProviderFactory.delete(f);
        } catch (Exception e) {
            Log.e(TAG, "could not delete saved card", e);
        }
        MapItem mi = MapView.getMapView().getRootGroup().deepFindUID(uid);
        if (mi != null) mi.removeFromGroup();
    }

    // ------------------------------------------------------------------ 9-line requests

    /**
     * Every 9-line request on the map, newest first: ours, other devices' and those made with the
     * stock CASEVAC tool. The map marker is the record, so edits made in the stock 9-line form and
     * requests made on this device are included; nothing is stored separately.
     */
    List<NineLine> requests() {
        List<NineLine> out = new ArrayList<>();
        for (MapItem mi : MapView.getMapView().getRootGroup().deepFindItems("type", CotCodec.TYPE_NINE_LINE)) {
            NineLine n = request(mi);
            if (n != null) out.add(n);
        }
        Collections.sort(out, new Comparator<NineLine>() {
            @Override public int compare(NineLine a, NineLine b) { return Long.compare(b.updated, a.updated); }
        });
        return out;
    }

    /** The request with this UID as it is on the map now, or null. */
    NineLine request(String uid) {
        return request(MapView.getMapView().getRootGroup().deepFindUID(uid));
    }

    private NineLine request(MapItem mi) {
        if (mi == null || !CotCodec.TYPE_NINE_LINE.equals(mi.getType())) return null;
        try {
            CotEvent ev = CotEventFactory.createCotEvent(mi);
            NineLine n = ev == null ? null : CotCodec.nineLineFromCot(ev.toString());
            if (n == null) return null;
            if (!n.fromKit) n.updated = mi.getMetaLong("lastUpdateTime", 0);
            return n;
        } catch (Exception e) {
            Log.e(TAG, "could not read 9-line " + mi.getUID(), e);
            return null;
        }
    }

    /** Requests that list this casualty card. */
    List<NineLine> requestsFor(String casualtyUid) {
        List<NineLine> out = new ArrayList<>();
        for (NineLine n : requests()) if (n.casualtyUids.contains(casualtyUid)) out.add(n);
        return out;
    }

    /** Open the request in ATAK's own 9-line form. Returns false if it is no longer on the map. */
    boolean openNative(String uid) {
        if (MapView.getMapView().getRootGroup().deepFindUID(uid) == null) return false;
        Intent i = new Intent("com.atakmap.android.MED_LINE");
        i.putExtra("targetUID", uid);
        AtakBroadcast.getInstance().sendBroadcast(i);
        return true;
    }

    boolean send(NineLine n) {
        n.updated = System.currentTimeMillis();
        return publish(CotCodec.toCot(n, System.currentTimeMillis(), STALE_MS), true);
    }

    private boolean publish(String xml, boolean external) {
        CotEvent ev = CotEvent.parse(xml);
        if (ev == null || !ev.isValid()) {
            Log.e(TAG, "generated CoT was rejected by ATAK");
            return false;
        }
        CotMapComponent.getInternalDispatcher().dispatch(ev);
        if (external) CotMapComponent.getExternalDispatcher().dispatch(ev);
        return true;
    }

    @Override
    public void onCotEvent(CotEvent ev, Bundle extras) {
        try {
            if (ev == null || !CotCodec.TYPE_CASUALTY.equals(ev.getType()) || ev.getDetail() == null
                    || ev.getDetail().getFirstChildByName(0, CotCodec.DETAIL_CASUALTY) == null) return;
            accept(CotCodec.casualtyFromCot(ev.toString()));
        } catch (Exception e) {
            Log.e(TAG, "failed to handle incoming casualty", e);
        }
    }

    /** Merge the card a casualty marker carries, if it is newer than ours. */
    private void acceptFromMarker(MapItem item) {
        if (!isCasualtyUid(item.getUID()) || !CotCodec.TYPE_CASUALTY.equals(item.getType())) return;
        try {
            CotEvent ev = CotEventFactory.createCotEvent(item);
            if (ev == null || ev.getDetail() == null
                    || ev.getDetail().getFirstChildByName(0, CotCodec.DETAIL_CASUALTY) == null) return;
            accept(CotCodec.casualtyFromCot(ev.toString()));
        } catch (Exception e) {
            Log.e(TAG, "could not read casualty " + item.getUID(), e);
        }
    }

    /** Store a received card if it supersedes ours, save it and tell the UI. */
    private void accept(final Casualty c) {
        try {
            if (c == null) return;
            Casualty old = store.get(c.uid);
            Vitals before = old == null ? null : old.latestVitals();
            if (!store.mergeRemote(c)) return;
            write(new File(dir, safe(c.uid) + ".cot"), CotCodec.toCot(c, System.currentTimeMillis(), STALE_MS));
            refreshIcon(c.uid);
            changed();
            final List<String> fresh = alerts.newAlerts(before, c.latestVitals());
            final MapView mv = MapView.getMapView();
            mv.post(new Runnable() {
                @Override public void run() {
                    if (!fresh.isEmpty())
                        Toast.makeText(mv.getContext(), "CASUALTY " + c.label() + ": " + fresh, Toast.LENGTH_LONG).show();
                    if (onRemoteChange != null) onRemoteChange.run();
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "failed to handle incoming casualty", e);
        }
    }

    private static String safe(String uid) { return uid.replaceAll("[^A-Za-z0-9._-]", "_"); }

    private static void write(File f, String s) {
        try (OutputStream os = IOProviderFactory.getOutputStream(f)) {
            os.write(s.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.e(TAG, "could not save " + f.getName(), e);
        }
    }

    private static String read(File f) throws Exception {
        try (InputStream is = IOProviderFactory.getInputStream(f)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
