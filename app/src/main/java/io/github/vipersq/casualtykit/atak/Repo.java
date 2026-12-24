package io.github.vipersq.casualtykit.atak;

import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Toast;

import com.atakmap.android.cot.CotMapComponent;
import com.atakmap.coremap.cot.event.CotDetail;
import com.atakmap.coremap.maps.time.CoordinatedTime;
import io.github.vipersq.casualtykit.core.crdt.CardCodec;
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
import com.atakmap.comms.CotStreamListener;
import com.atakmap.comms.TAKServer;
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
import java.util.LinkedHashMap;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.CasualtyStore;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.Nationalities;
import io.github.vipersq.casualtykit.core.NineLine;
import io.github.vipersq.casualtykit.core.Photo;
import io.github.vipersq.casualtykit.core.SendLog;
import io.github.vipersq.casualtykit.core.Vitals;
import io.github.vipersq.casualtykit.core.VitalsAlerts;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.Entry;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;
import io.github.vipersq.casualtykit.core.crdt.CardCot;
import io.github.vipersq.casualtykit.core.crdt.Digest;
import io.github.vipersq.casualtykit.core.store.CardStorage;
import io.github.vipersq.casualtykit.core.store.Draft;
import io.github.vipersq.casualtykit.core.store.Migration;
import io.github.vipersq.casualtykit.core.store.CardCache;
import io.github.vipersq.casualtykit.core.store.Summary;

/** Glue between the platform-neutral core and ATAK: storage, map markers and the network. */
class Repo implements CotServiceRemote.CotEventListener {
    private static final String TAG = "CasualtyKit";
    /** Cards stay on other devices' maps for a day without a refresh. */
    static final long STALE_MS = 24L * 60 * 60 * 1000;

    /** What the screens show: for a card that merges, the casualty the card projects to. */
    final CasualtyStore store = new CasualtyStore();
    /**
     * The cards that merge, by uid. A casualty in {@link #store} without one came from a version
     * that replaces whole cards and has not been edited here since; it becomes a card when it is.
     * A withdrawn card stays here, and off the list and the map, so an old copy cannot bring it back.
     * With the database only the cards used last are held in memory; see {@link CardCache}.
     */
    private final CardCache cards = new CardCache(CARDS_HELD);
    /** Cards held in memory while the database holds the rest; enough for the screens and a burst of updates. */
    private static final int CARDS_HELD = 256;
    /** Stored cards that could not be read at start: kept as they are and never written over. */
    private final java.util.Set<String> unreadable = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
    /** The summary of every card on this device, by uid: handovers and conflicts for the list. */
    private final Map<String, Summary> summaries = new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * Casualties whose card a newer version wrote. They are shown as that version describes them
     * and never turned into a card here. Known for this run only: the copy kept on disk does not
     * carry the newer card.
     */
    private final java.util.Set<String> newer = new java.util.HashSet<>();
    /** Casualties a 0.6.1 device sent: shown as they came, read-only. */
    private final java.util.Set<String> receivedOld = new java.util.HashSet<>();
    /** Cards waiting to be sent again because this device holds more than the copy it received. */
    private final Map<String, Runnable> resends = new HashMap<>();
    private static final long RESEND_DELAY_MS = 800;
    /**
     * Up to this much is added to {@link #RESEND_DELAY_MS}, so that of several devices holding more
     * than a sender, one usually answers first and the others see its copy and stay silent.
     */
    private static final int RESEND_JITTER_MS = 1500;
    private final java.util.Random jitter = new java.util.Random();
    /** Cards this device sent lately, sent again when the server link comes back. Kept in {@link #SEND_LOG}. */
    private SendLog sendLog = new SendLog();
    private static final String SEND_LOG = "sendlog.txt";
    /** Wait after a link comes up before sending, so ATAK has finished its own start on the link. */
    private static final long FLUSH_DELAY_MS = 3000;
    /** A marker's point settles this long before it is read, so a drag or an import is read once. */
    private static final long MOVE_SETTLE_MS = 500;
    /** Casualty markers whose point is watched; see {@link #moveListener}. */
    private final Map<PointMapItem, Boolean> watched = new IdentityHashMap<>();
    /** Per uid, the pending read of a marker that moved. */
    private final Map<String, Runnable> pendingMoves = new HashMap<>();
    /**
     * A marker is taken off the map this long after the last request, so an import ATAK is still
     * running has finished: ATAK looks the item up again right after adding it and fails on a
     * missing one, which can leave a dot on the map that no lookup finds.
     */
    private static final long REMOVE_SETTLE_MS = 1000;
    /** Per uid, the pending removal of a marker. */
    private final Map<String, Runnable> pendingRemovals = new HashMap<>();
    /**
     * ATAK moves a marker without an ITEM_REFRESH when an event changes only its point, so a move
     * made on a device without the plugin never reaches {@link #iconListener}. Read the marker once
     * its point has settled; {@link #receive} records the move if the card is otherwise ours.
     */
    private final PointMapItem.OnPointChangedListener moveListener = new PointMapItem.OnPointChangedListener() {
        @Override public void onPointChanged(final PointMapItem item) {
            final String uid = item.getUID();
            if (!isCasualtyUid(uid)) return;
            Log.d(TAG, "marker moved: " + uid + ", reading it shortly");
            final MapView mv = MapView.getMapView();
            Runnable r = new Runnable() {
                @Override public void run() {
                    synchronized (pendingMoves) { if (pendingMoves.get(uid) == this) pendingMoves.remove(uid); else return; }
                    Log.d(TAG, "reading moved marker " + uid);
                    if (started) acceptFromMarker(item);
                }
            };
            Runnable old;
            synchronized (pendingMoves) { old = pendingMoves.put(uid, r); }
            if (old != null) mv.removeCallbacks(old);
            mv.postDelayed(r, MOVE_SETTLE_MS);
        }
    };
    /** Tells us when a TAK Server link goes down or comes back. */
    private ServerLink link;
    final VitalsAlerts alerts = new VitalsAlerts();
    /** Resolved in {@link #start()} so the class can be constructed without a running ATAK. */
    private File dir;
    /**
     * The card database, or null while this run keeps the cards in one file each: before the
     * database is opened, and for the whole run when it could not be opened or the copy of the
     * files into it could not be verified. See docs/adr/0001-scale-card-store-and-list.md.
     */
    private volatile SqliteCardStorage storage;
    private static final String DB_NAME = "cards.sqlite";
    /** Where the card files go once they are in the database: a backup, never loaded again. */
    private static final String MIGRATED = "migrated";
    /** The photo files; what cards and drafts need of them is in {@link #photosHeld}. */
    private volatile AttachmentStore photos;
    /**
     * Whether every stored card and draft is known, so that a photo none of them names is not
     * needed. False while they load, and for a run that could not open the database: photos are
     * only added then, and the next start that reads it all deletes what is not needed.
     */
    private volatile boolean photosKnown;
    /** The photos named by stored cards this version cannot read or shows as a newer version wrote them, by uid. */
    private final Map<String, java.util.Set<String>> photosOfUnread = new java.util.concurrent.ConcurrentHashMap<>();
    /** As {@link #photosOfUnread}, for stored drafts that cannot be read. */
    private final Map<String, java.util.Set<String>> photosOfUnreadDrafts = new java.util.concurrent.ConcurrentHashMap<>();
    /** Set by the UI; called on the UI thread when a record arrives from the network. */
    Runnable onRemoteChange;
    /** Set by the plugin; called on the UI thread whenever the set of cards changes, e.g. to recolour the tool icon. */
    Runnable onAnyChange;
    /** Set by the UI; called on the UI thread whenever the set of cards changes, also by this device. */
    Runnable onCardsChange;
    /** Set by the UI; called on the UI thread when a 9-line request appears, changes or goes away on the map. */
    Runnable onRequestsChange;
    private final Runnable requestsChanged = new Runnable() {
        @Override public void run() { if (onRequestsChange != null) onRequestsChange.run(); }
    };
    private boolean started;
    /** True between {@link #start()} and {@link #stop()}; read by background maintenance. */
    private final java.util.concurrent.atomic.AtomicBoolean running = new java.util.concurrent.atomic.AtomicBoolean();
    /** Single-thread executor for marker restore passes so rapid map-rule updates do not spawn many threads. */
    private java.util.concurrent.ExecutorService markerExecutor;
    private final java.util.concurrent.atomic.AtomicBoolean restoreQueued = new java.util.concurrent.atomic.AtomicBoolean();
    /** Single-thread executor for heavy background DB/file deletions. */
    private java.util.concurrent.ExecutorService ioExecutor;
    /** Guards pendingDeletes against concurrent persist() and background removeAll(). */
    private final Object deleteLock = new Object();
    /** Uids queued for background deletion; removed if persisted again before deletion runs. */
    private final java.util.Set<String> pendingDeletes = new java.util.HashSet<>();
    /** Marker written before a full wipe so an interrupted wipe finishes on the next start. */
    private static final String WIPE_MARKER = "wipe_pending";
    /** Takes its place once the cards are gone, until the files beside them are too. The next start then has a new database, which stays. */
    private static final String WIPE_FILES_MARKER = "wipe_files_pending";
    /** Commands from adb for testing; debug builds only. */
    private DebugCommands debug;
    private static final String META_ICON = "casualtykit_icon";
    /** Gives our markers their status icon whenever ATAK adds or refreshes them (also after a restart). */
    private final MapEventDispatcher.MapEventDispatchListener iconListener = new MapEventDispatcher.MapEventDispatchListener() {
        @Override public void onMapEvent(MapEvent event) {
            try {
                MapItem item = event.getItem();
                if (item == null) return;
                if (CotCodec.TYPE_NINE_LINE.equals(item.getType())) {
                    if (!MapEvent.ITEM_REMOVED.equals(event.getType())) applyRequestMenu(item);
                    requestCount = -1;
                    // Several events can arrive for one change; refresh the screen once.
                    MapView mv = MapView.getMapView();
                    mv.removeCallbacks(requestsChanged);
                    mv.postDelayed(requestsChanged, 300);
                } else {
                    final MapEvent ev = event;
                    // A marker the map's choice did not show yet stays hidden while its card is read,
                    // so a card that should be hidden does not flash on the map first.
                    if (MapEvent.ITEM_ADDED.equals(event.getType()) && isCasualtyUid(item.getUID()) && !mapShownHas(item.getUID())
                            && item.getVisible()) item.setVisible(false);
                    if (isCasualtyUid(item.getUID()) && whenLoaded(item.getUID(), new Runnable() { @Override public void run() { onMapEvent(ev); } })) return;
                    boolean removed = MapEvent.ITEM_REMOVED.equals(event.getType());
                    if (isCasualtyUid(item.getUID())) {
                        Log.d(TAG, "map event " + event.getType() + " " + item.getUID() + " item "
                                + System.identityHashCode(item) + (item.getGroup() == null ? " (in no group)" : ""));
                    }
                    if (removed) { markerSeen.remove(item.getUID()); oldCopySeen.remove(item.getUID()); }
                    // An item already taken off the map: nothing to read or watch.
                    if (!removed && item.getGroup() == null) return;
                    // ATAK imports card events as spot markers itself and then skips the CoT
                    // listeners, so a card from another device only shows up here.
                    if (!removed) acceptFromMarker(item);
                    watch(item, !removed);
                    applyIcon(item, false);
                    if (!removed) showOrHide(item);
                }
            } catch (Exception e) {
                Log.e(TAG, "could not set marker icon", e);
            }
        }
    };

    void start() {
        if (started) return;
        started = true;
        running.set(true);
        restoreQueued.set(false);
        markerExecutor = java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "casualtykit-markers"));
        ioExecutor = java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "casualtykit-io"));
        dir = FileSystemUtils.getItem("tools/casualtykit");
        photos = new AttachmentStore(new File(dir, "attachments"), this::photosHeld, PhotoLimit::bytes);
        photosKnown = false;
        final long startedAt = System.currentTimeMillis();
        final AttachmentStore files = photos;
        onIo(() -> files.tidy(startedAt));
        synchronized (whileLoading) { loaded = false; whileLoading.clear(); markerEvents.clear(); }
        // Listen from the start, so nothing that arrives while the cards load is missed; what
        // arrives is held until they are loaded (see whenLoaded).
        CommsMapComponent.getInstance().addOnCotEventListener(this);
        MapEventDispatcher med = MapView.getMapView().getMapEventDispatcher();
        med.addMapEventListener(MapEvent.ITEM_ADDED, iconListener);
        med.addMapEventListener(MapEvent.ITEM_REFRESH, iconListener);
        med.addMapEventListener(MapEvent.ITEM_REMOVED, iconListener);
        // 9-line markers already on the map get the menu with "open request" now; later ones as they come.
        for (MapItem mi : MapView.getMapView().getRootGroup().deepFindItems("type", CotCodec.TYPE_NINE_LINE))
            applyRequestMenu(mi);
        // Reading and decoding every card takes seconds with thousands of them: not on the UI thread.
        final long begin = SystemClock.uptimeMillis();
        Thread loader = new Thread(new Runnable() {
            @Override public void run() {
                final int n = openAndLoad();
                if (!started) return;
                finishWipeOfFiles();
                loadSendLog();
                List<Runnable> held;
                synchronized (whileLoading) {
                    loaded = true;
                    held = new ArrayList<>(whileLoading);
                    whileLoading.clear();
                    markerEvents.clear();
                }
                Log.i(TAG, "loaded " + n + " stored cards in " + (SystemClock.uptimeMillis() - begin) + " ms; "
                        + held.size() + " events held meanwhile");
                // What arrived while loading, in the order it came. Here, not on the UI thread:
                // there can be hundreds, and events are handled off the UI thread anyway.
                long replay = SystemClock.uptimeMillis();
                for (Runnable r : held) {
                    try { r.run(); } catch (Exception e) { Log.e(TAG, "could not handle a held event", e); }
                }
                if (!held.isEmpty()) Log.i(TAG, "handled the held events in " + (SystemClock.uptimeMillis() - replay) + " ms");
                postToMap(new Runnable() {
                    @Override public void run() { finishStart(); }
                }, 0);
            }
        }, "casualtykit-load");
        loader.start();
    }

    /**
     * Opens the card database, copying the card files into it the first time, and reads the cards.
     * Falls back to the files for this run when the database cannot be used; then nothing is
     * written to the database, so the next start copies the files again. Returns how many cards
     * were read. Runs on the loader thread.
     */
    private int openAndLoad() {
        SqliteCardStorage db = null;
        try {
            if (!IOProviderFactory.exists(dir)) IOProviderFactory.mkdirs(dir);
            finishPendingWipe();
            db = new SqliteCardStorage(new File(dir, DB_NAME));
            if (db.meta(Migration.DONE) == null) migrate(db);
            if (db.meta(Migration.DONE) != null) {
                storage = db;
                final SqliteCardStorage from = db;
                cards.setLoader(new CardCache.Loader() {
                    @Override public Card load(String uid) throws Exception { String e = from.event(uid); return e == null ? null : CardCot.fromCot(e); }
                });
                List<CardStorage.Row> rows = db.loadForStart(Summary.prefix());
                rows.addAll(adoptLeftovers(db, rows));
                moveToMigrated();
                int n = loadRows(db, rows);
                for (Map.Entry<String, String> e : db.eventsOfUnknownKinds().entrySet()) photosOfUnread.put(e.getKey(), Photo.shasIn(e.getValue()));
                // Without every card and draft it is not known which photos are not needed.
                if (loadDrafts(db)) { photosKnown = true; sweepPhotos(); }
                compactLater();
                return n;
            }
            Log.w(TAG, "the card database did not verify; this run keeps the cards in files");
        } catch (Exception e) {
            Log.e(TAG, "could not open the card database; this run keeps the cards in files", e);
        }
        if (db != null) db.close();
        storage = null;
        return loadFiles();
    }

    /** Copies the card files and the send log into {@code db}; see {@link Migration#run}. */
    private void migrate(SqliteCardStorage db) throws Exception {
        long begin = SystemClock.uptimeMillis();
        Map<String, String> files = new LinkedHashMap<>();
        Map<String, Long> modified = new HashMap<>();
        File[] list = IOProviderFactory.listFiles(dir);
        if (list != null) {
            for (File f : list) {
                if (!f.getName().endsWith(".cot") || IOProviderFactory.isDirectory(f)) continue;
                files.put(f.getName(), read(f));
                modified.put(f.getName(), IOProviderFactory.lastModified(f));
            }
        }
        File log = new File(dir, SEND_LOG);
        String sent = IOProviderFactory.exists(log) ? read(log) : null;
        Migration.Result r = Migration.run(files, modified, sent, db);
        Log.i(TAG, "copied " + r.copied.size() + " card files into the database (" + r.skipped.size()
                + " hold no casualty), verified=" + r.verified + ", in " + (SystemClock.uptimeMillis() - begin) + " ms");
    }

    /**
     * Card files found after the copy, written by an older version run since: those of cards the
     * database does not hold are stored and returned; for the others the database is newer. The
     * files are moved away afterwards in either case.
     */
    private List<CardStorage.Row> adoptLeftovers(SqliteCardStorage db, List<CardStorage.Row> held) throws Exception {
        List<CardStorage.Row> out = new ArrayList<>();
        File[] list = IOProviderFactory.listFiles(dir);
        if (list == null) return out;
        java.util.Set<String> have = new java.util.HashSet<>();
        for (CardStorage.Row r : held) have.add(r.uid);
        for (File f : list) {
            if (!f.getName().endsWith(".cot") || IOProviderFactory.isDirectory(f)) continue;
            String event = read(f);
            CardStorage.Kind kind = Migration.kindOf(event);
            String uid = kind == null ? null : Migration.uidOf(event);
            if (uid == null || !have.add(uid)) continue;
            out.add(new CardStorage.Row(uid, kind, event, IOProviderFactory.lastModified(f)));
        }
        if (!out.isEmpty()) {
            db.putAll(out);
            Log.i(TAG, "stored " + out.size() + " card files an older version wrote since the copy");
        }
        return out;
    }

    /**
     * Moves the card files and the send log into {@link #MIGRATED} once they are in the database.
     * Also moves files an older version wrote here later; see {@link #adoptLeftovers}.
     */
    private void moveToMigrated() {
        File[] list = IOProviderFactory.listFiles(dir);
        if (list == null) return;
        File to = new File(dir, MIGRATED);
        int n = 0;
        for (File f : list) {
            String name = f.getName();
            if (!(name.endsWith(".cot") || name.equals(SEND_LOG)) || IOProviderFactory.isDirectory(f)) continue;
            try {
                if (!IOProviderFactory.exists(to)) IOProviderFactory.mkdirs(to);
                File dest = new File(to, name);
                if (IOProviderFactory.exists(dest)) IOProviderFactory.delete(dest);
                if (IOProviderFactory.renameTo(f, dest)) n++;
                else Log.w(TAG, "could not move " + name + " to " + MIGRATED);
            } catch (Exception e) {
                Log.e(TAG, "could not move " + name + " to " + MIGRATED, e);
            }
        }
        if (n > 0) Log.i(TAG, "moved " + n + " files to " + MIGRATED);
    }

    /** Reads the card files, as versions before the database did; returns how many were read. */
    private int loadFiles() {
        int n = 0;
        try {
            if (!IOProviderFactory.exists(dir)) IOProviderFactory.mkdirs(dir);
            File[] files = IOProviderFactory.listFiles(dir);
            if (files != null) {
                for (File f : files) {
                    if (!f.getName().endsWith(".cot")) continue;
                    loadEvent(read(f));
                    n++;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "could not load saved casualties", e);
        }
        return n;
    }

    /** Takes in one stored event, as it was written or received, holding its card. For a run on files. */
    private void loadEvent(String xml) {
        Card card = CardCot.fromCot(xml);
        if (card != null) {
            synchronized (this) { cards.put(card.uid, card); }
            take(card.uid, CardStorage.Kind.CRDT, Summary.of(card));
            return;
        }
        Casualty c = CotCodec.casualtyFromCot(xml);
        if (c != null) take(c.uid, CardCot.hasCard(xml) ? CardStorage.Kind.NEWER : CardStorage.Kind.LEGACY, Summary.of(c));
    }

    /**
     * Takes in the stored cards from their summaries, decoding an event only where the summary is
     * missing, of an older version or cannot be read; those summaries are made again and stored.
     * Returns how many cards were read.
     */
    private int loadRows(SqliteCardStorage db, List<CardStorage.Row> rows) throws Exception {
        long begin = SystemClock.uptimeMillis();
        Map<String, String> remade = new LinkedHashMap<>();
        int broken = 0;
        for (CardStorage.Row row : rows) {
            Summary sum = Summary.decode(row.summary);
            if (sum == null) {
                String event = row.event != null ? row.event : db.event(row.uid);
                sum = Summary.fromEvent(row.kind, event);
                if (sum == null) {
                    // Kept as it is, never dropped or written over: logged and left out of the list.
                    Log.e(TAG, "stored card " + row.uid + " could not be read; it is kept but not listed");
                    unreadable.add(row.uid);
                    if (event != null) photosOfUnread.put(row.uid, Photo.shasIn(event));
                    if (row.kind == CardStorage.Kind.CRDT) synchronized (this) { cards.known(row.uid); }
                    broken++;
                    continue;
                }
                remade.put(row.uid, sum.encode());
            }
            if (row.kind == CardStorage.Kind.NEWER) {
                String event = row.event != null ? row.event : db.event(row.uid);
                if (event != null) photosOfUnread.put(row.uid, Photo.shasIn(event));
            }
            take(row.uid, row.kind, sum);
        }
        if (!remade.isEmpty()) db.setSummaries(remade);
        Log.i(TAG, "read " + rows.size() + " stored cards: " + (rows.size() - remade.size() - broken) + " from summaries, "
                + remade.size() + " summaries made again, " + broken + " unreadable, in " + (SystemClock.uptimeMillis() - begin) + " ms");
        return rows.size();
    }

    /** Lists a stored card from its summary, as reading its event would. */
    private void take(String uid, CardStorage.Kind kind, Summary sum) {
        summaries.put(uid, sum);
        if (kind == CardStorage.Kind.CRDT) {
            synchronized (this) { cards.known(uid); }
            if (!sum.voided) store.putLocal(sum.casualty);
            return;
        }
        store.mergeRemote(sum.casualty);
        if (kind == CardStorage.Kind.NEWER) synchronized (this) { newer.add(uid); }
        if (kind == CardStorage.Kind.RECEIVED_OLD) synchronized (this) { receivedOld.add(uid); }
    }

    /**
     * Stores a card's event with its summary, in the database or, when this run keeps files, in its
     * file. The summary is always made from the same card as the event, and written with it.
     */
    private void persist(String uid, CardStorage.Kind kind, String event, Summary sum) {
        if (unreadable.contains(uid)) {
            Log.w(TAG, "not storing " + uid + ": its stored card could not be read and is kept as it is");
            return;
        }
        // An earlier or newer version's casualty is stored as an event that may round some values;
        // its summary is made from that event, as a restart would read it.
        if (kind != CardStorage.Kind.CRDT) {
            Summary again = Summary.fromEvent(kind, event);
            if (again != null) sum = again;
        }
        // A photo is never in neither of the two: see photosHeld.
        java.util.Set<String> unread = kind == CardStorage.Kind.NEWER ? Photo.shasIn(event) : null, named = unread == null ? null : photosOfUnread.put(uid, unread);
        Summary was = summaries.put(uid, sum);
        java.util.Set<String> gained = sum.photos();
        if (was != null) gained.removeAll(was.photos());
        photos.named(gained);
        if (unread != null) photos.named(unread); else named = photosOfUnread.remove(uid);
        java.util.Set<String> lost = was == null ? new java.util.HashSet<>() : was.photos();
        if (named != null) lost.addAll(named);
        lost.removeAll(sum.photos());
        synchronized (deleteLock) {
            pendingDeletes.remove(uid);
            SqliteCardStorage db = storage;
            if (db == null) write(new File(dir, safe(uid) + ".cot"), event);
            else try {
                db.put(new CardStorage.Row(uid, kind, event, System.currentTimeMillis(), sum.encode()));
            } catch (Exception e) {
                Log.e(TAG, "could not save card " + uid, e);
                // The card stored still names them.
                lost.clear();
            }
        }
        checkPhotos(lost);
        adoptPhotos(gained);
    }

    /** Removes a card's stored event. */
    private void unpersist(String uid) {
        synchronized (deleteLock) {
            pendingDeletes.remove(uid);
            SqliteCardStorage db = storage;
            try {
                if (db != null) { db.remove(uid); return; }
                File f = new File(dir, safe(uid) + ".cot");
                if (IOProviderFactory.exists(f)) IOProviderFactory.delete(f);
            } catch (Exception e) {
                Log.e(TAG, "could not delete saved card " + uid, e);
            }
        }
    }

    // ------------------------------------------------------------------ drafts

    /** Edits not saved yet, by card; see {@link Draft}. All of them are held: there are as many as cards left half edited. */
    private final Map<String, Draft> drafts = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Takes up the stored drafts, and stores those kept while the database was not open yet. False
     * when they could not be read. Loader thread.
     */
    private boolean loadDrafts(SqliteCardStorage db) {
        try {
            Map<String, String> unread = new HashMap<>();
            List<Draft> stored = db.drafts(unread);
            for (Map.Entry<String, String> e : unread.entrySet()) photosOfUnreadDrafts.put(e.getKey(), Photo.shasIn(e.getValue()));
            for (Draft d : drafts.values()) { db.putDraft(d); photosOfUnreadDrafts.remove(d.uid); }
            for (Draft d : stored) if (!drafts.containsKey(d.uid)) drafts.put(d.uid, d);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "could not read the drafts", e);
            return false;
        }
    }

    /** The draft of a card, or null. */
    Draft draft(String uid) { return drafts.get(uid); }

    List<Draft> drafts() { return new ArrayList<>(drafts.values()); }

    /** Whether drafts are still there after ATAK is stopped; without the database they are in memory only. */
    boolean draftsStored() { return storage != null; }

    /** Keeps a draft on this device, replacing the card's earlier one. */
    void keepDraft(final Draft d) {
        Draft was = drafts.put(d.uid, d);
        // Reading them takes a moment, and one that begins later sees the draft.
        if (photos.deleting()) photos.named(d.photos());
        draftIo(db -> db.putDraft(d));
        if (was != null) checkPhotosOf(java.util.Collections.singletonList(was));
        java.util.Set<String> named = photosOfUnreadDrafts.remove(d.uid);
        if (named != null) checkPhotos(named);
    }

    /** Removes the draft of a card; true when there was one. */
    boolean dropDraft(final String uid) {
        Draft was = drafts.remove(uid);
        if (was == null) return false;
        draftIo(db -> db.removeDraft(uid));
        checkPhotosOf(java.util.Collections.singletonList(was));
        return true;
    }

    /** Removes every draft and returns how many there were. Saved cards stay as they are. */
    int dropDrafts() {
        int n = drafts.size();
        java.util.Set<String> lost = new java.util.HashSet<>();
        for (java.util.Set<String> named : photosOfUnreadDrafts.values()) lost.addAll(named);
        List<Draft> gone = drafts();
        drafts.clear();
        // Also those that could not be read.
        photosOfUnreadDrafts.clear();
        draftIo(SqliteCardStorage::removeDrafts);
        checkPhotos(lost);
        checkPhotosOf(gone);
        return n;
    }

    // ------------------------------------------------------------------ photos

    /**
     * Makes a photo of the picture in {@code picture} for the open form of {@code card}. The form
     * puts it on its casualty; the file stays until the form is done with ({@link #releasePhotos})
     * and no card or draft names it. Slow: not on the UI thread.
     */
    Photo addPhoto(String card, File picture, long time) throws AttachmentStore.Refused { return photos.add(card, picture, time); }

    /** The open form of {@code card} was saved, kept as a draft or given up. */
    void releasePhotos(String card) { checkPhotos(photos.release(card)); }

    /**
     * Every photo a card or a draft on this device needs the file of. In the order in which a photo
     * can move on, from a draft to its card, so that one that does so meanwhile is seen in one of them.
     */
    private java.util.Set<String> photosHeld() {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (java.util.Set<String> named : photosOfUnreadDrafts.values()) out.addAll(named);
        for (Draft d : drafts.values()) out.addAll(d.photos());
        for (java.util.Set<String> named : photosOfUnread.values()) out.addAll(named);
        for (Summary s : summaries.values()) if (s.casualty != null && !s.casualty.photos.isEmpty()) out.addAll(s.photos());
        return out;
    }

    /**
     * Deletes the files of these photos unless something still needs them, on the storage thread:
     * asked there and then, so a card saved or received again meanwhile keeps its photos.
     */
    private void checkPhotos(java.util.Set<String> shas) {
        if (shas.isEmpty()) return;
        final List<String> check = new ArrayList<>(shas);
        final AttachmentStore files = photos;
        onIo(() -> deleteUnheld(files, check));
    }

    /** As {@link #checkPhotos}, for drafts that were removed or replaced; they are read on the storage thread too. */
    private void checkPhotosOf(final List<Draft> gone) {
        final AttachmentStore files = photos;
        onIo(() -> {
            java.util.Set<String> lost = new java.util.HashSet<>();
            for (Draft d : gone) lost.addAll(d.photos());
            deleteUnheld(files, lost);
        });
    }

    private void deleteUnheld(AttachmentStore files, java.util.Collection<String> shas) {
        if (shas.isEmpty() || !photosKnown || files != photos) return;
        final AttachmentStore.Deletion d = files.unheld(shas);
        inTurns(d, () -> {
            int n = d.gone.shas.size();
            if (n > 0) Log.i(TAG, "deleted " + n + " photos no card or draft has any more; lock held " + d.cost());
        });
    }

    /** How long photos are deleted before what else waits for the storage thread gets its turn. */
    private static final long DELETE_MS = 100;

    /**
     * Deletes photos on the storage thread, a few at a time: thousands take a minute, and drafts and
     * received photos would wait for all of them. A stop of the plugin ends it: the next start deletes
     * what nothing needs. {@code then} runs there once all are gone.
     */
    private void inTurns(final AttachmentStore.Deletion d, final Runnable then) { inTurns(ioExecutor, d, then); }

    private void inTurns(final java.util.concurrent.ExecutorService io, final AttachmentStore.Deletion d, final Runnable then) {
        if (d.some(DELETE_MS)) { then.run(); return; }
        try {
            if (io != null) { io.execute(guarded(() -> inTurns(io, d, then))); return; }
        } catch (java.util.concurrent.RejectedExecutionException ignored) { }
        d.end();
        Log.i(TAG, "stopped while photos were deleted; " + d.gone.shas.size() + " are gone");
    }

    private void sweepPhotos() {
        final AttachmentStore files = photos;
        onIo(() -> {
            // Everything was removed meanwhile, which takes care of the photos too.
            if (storage == null || files != photos) return;
            files.adopt(null);
            final AttachmentStore.Deletion d = files.sweep();
            inTurns(d, () -> {
                int n = d.gone.shas.size();
                Log.i(TAG, "photos at start: " + files.stats() + (n > 0 ? ", deleted " + n + " not needed; lock held " + d.cost() : ""));
            });
        });
    }

    /** Sends and takes in photos; there while the plugin runs. */
    PhotoTransfer transfer;
    /** Photos came in for cards here; on the UI thread. */
    Runnable onPhotos;

    java.io.File packPhotos(String name, String manifest, List<String> shas) throws java.io.IOException { return photos.pack(name, manifest, shas); }
    void dropPacked(java.io.File zip) { photos.dropPacked(zip); }

    /** Photos that came before the card that names them. */
    private void adoptPhotos(final java.util.Set<String> shas) {
        if (shas.isEmpty()) return;
        final AttachmentStore files = photos;
        onIo(() -> {
            int n = files.adopt(shas);
            if (n == 0) return;
            Log.i(TAG, n + " photos had waited for their card");
            photosCame();
        });
    }

    private void photosCame() { postToMap(() -> { if (onPhotos != null) onPhotos.run(); }, 0); }

    interface Taken { void done(PhotoTransfer.Taken t); }

    /**
     * Takes in the files of a received package, said to be of {@code card}, and deletes them and
     * their folder where ATAK put them. {@code then} runs on the storage thread.
     */
    void takeInPhotos(final String card, final List<File> received, final Taken then) {
        final AttachmentStore files = photos;
        onIo(() -> {
            PhotoTransfer.Taken t = new PhotoTransfer.Taken();
            int late = files.expire(System.currentTimeMillis());
            if (late > 0) Log.i(TAG, "deleted " + late + " photos whose card did not come");
            int looked = 0;
            for (File f : received) {
                String sha = looked++ < PhotoTransfer.MAX_FILES ? AttachmentStore.check(f) : null;
                try {
                    if (sha == null || takenOff(card, sha)) t.dropped++;
                    else if (files.takeIn(sha, f)) t.here++;
                    else t.waiting++;
                } catch (AttachmentStore.Refused e) {
                    Log.w(TAG, "a photo was not kept: " + e.getMessage(), e.getCause());
                    if (e.why == AttachmentStore.Refused.Why.FULL) t.full++;
                    else if (e.why == AttachmentStore.Refused.Why.NO_SPACE) t.noSpace++;
                    else if (e.why == AttachmentStore.Refused.Why.WAITING) t.tooMany++;
                    else t.dropped++;
                } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) {
                    // This thread also stores the cards: one photo too many must not end it.
                    Log.w(TAG, "could not take in a photo", e);
                    t.dropped++;
                }
                deleteUnpacked(f);
            }
            if (t.here > 0) photosCame();
            then.done(t);
        });
    }

    /** Whether this photo is not to come back: its card was withdrawn, or the photo was removed from it, and nothing else names it. */
    private boolean takenOff(String card, String sha) {
        Summary s = summaries.get(card);
        if (s == null || photosHeld().contains(sha)) return false;
        if (s.voided) return true;
        for (Entry e : snapshot(card).entries()) if (Entry.ATT.equals(e.kind) && sha.equals(e.get("sha"))) return true;
        return false;
    }

    /** Deletes a file ATAK unpacked, and the folders it leaves empty, up to the one for all packages. */
    private static void deleteUnpacked(File f) {
        if (!IOProviderFactory.delete(f)) Log.w(TAG, "could not delete a received file");
        File root = FileSystemUtils.getItem("tools/datapackage/files");
        try { root = root.getCanonicalFile(); } catch (java.io.IOException ignored) { }
        for (File d = f.getParentFile(); d != null && d.getPath().startsWith(root.getPath() + File.separator); d = d.getParentFile()) {
            File[] in = IOProviderFactory.listFiles(d);
            if (in == null || in.length > 0 || !IOProviderFactory.delete(d)) return;
        }
    }

    interface PhotosFound { void done(AttachmentStore.Found found); }

    /**
     * Looks for the photos {@code what} would take from this device, those older than {@code days}
     * for {@link AttachmentStore.Removal#OLD}. {@code then} runs on the UI thread, with null when it
     * is not known which are needed, as not every card and draft could be read.
     */
    void findPhotos(final AttachmentStore.Removal what, final int days, final PhotosFound then) { photosFor(what, days, null, then); }

    /**
     * Takes the photos {@link #findPhotos} found from this device, but for those needed since. Only
     * files go: no card or draft changes and nothing is sent. {@code then} gets what went.
     */
    void removePhotos(final AttachmentStore.Removal what, final int days, AttachmentStore.Found asked, final PhotosFound then) {
        photosFor(what, days, asked.shas, then);
    }

    private void photosFor(final AttachmentStore.Removal what, final int days, final java.util.Set<String> remove, final PhotosFound then) {
        final AttachmentStore files = photos;
        onIo(() -> {
            if (files != photos) return;
            if (!photosKnown && what != AttachmentStore.Removal.ALL) { postToMap(() -> then.done(null), 0); return; }
            java.util.Set<String> old = what == AttachmentStore.Removal.OLD
                    ? photosBefore(System.currentTimeMillis() - days * 24L * 60 * 60 * 1000) : java.util.Collections.<String>emptySet();
            if (remove == null) {
                final AttachmentStore.Found f = files.find(what, old);
                for (Draft d : drafts.values()) if (!java.util.Collections.disjoint(d.photos(), f.shas)) f.drafts++;
                for (java.util.Set<String> named : photosOfUnreadDrafts.values()) if (!java.util.Collections.disjoint(named, f.shas)) f.drafts++;
                postToMap(() -> then.done(f), 0);
                return;
            }
            final AttachmentStore.Deletion d = files.remove(what, old, remove);
            inTurns(d, () -> {
                Log.i(TAG, "removed " + d.gone.shas.size() + " photos from this device, " + d.gone.bytes + " bytes: " + what + "; lock held " + d.cost());
                if (!d.gone.shas.isEmpty()) photosCame();
                postToMap(() -> then.done(d.gone), 0);
            });
        });
    }

    /**
     * The photos taken before {@code time}, as every card that names them says. Not those on the form
     * of a draft, which someone is still at work on, nor those of a card or draft that cannot be read.
     */
    private java.util.Set<String> photosBefore(long time) {
        java.util.Set<String> old = new java.util.HashSet<>(), keep = new java.util.HashSet<>();
        for (Summary s : summaries.values()) if (s.casualty != null)
            for (Photo p : s.casualty.photos) (p.time > 0 && p.time < time ? old : keep).add(p.sha);
        for (Draft d : drafts.values()) keep.addAll(Photo.shasIn(d.form));
        for (java.util.Set<String> named : photosOfUnread.values()) keep.addAll(named);
        for (java.util.Set<String> named : photosOfUnreadDrafts.values()) keep.addAll(named);
        old.removeAll(keep);
        return old;
    }

    /** Bytes the photos on this device take, and whether another one is refused ({@link PhotoLimit}). */
    long photosUsed() { return photos.used(); }
    boolean photosFull() { return photos.full(); }

    /** Debug: the photo files here; see {@link AttachmentStore#stats}. */
    String photoStats() { return photos.stats(); }

    boolean hasPhoto(String sha) { return photos.has(sha); }
    byte[] photoBytes(String sha) throws java.io.IOException { return photos.read(sha); }
    java.io.File newPhotoTemp() throws java.io.IOException { return photos.newTemp(); }

    /** Runs a change of stored files on the storage thread, in the order asked for; here when that is stopped. */
    private void onIo(Runnable io) {
        java.util.concurrent.ExecutorService ex = ioExecutor;
        if (ex != null && !ex.isShutdown()) {
            try { ex.execute(guarded(io)); return; } catch (java.util.concurrent.RejectedExecutionException ignored) { }
        }
        guarded(io).run();
    }

    private static Runnable guarded(Runnable io) {
        return () -> { try { io.run(); } catch (Exception e) { Log.e(TAG, "a storage task failed", e); } };
    }

    /** The drafts of cards in an incident, or all of them when {@code incident} is null. */
    List<Draft> draftsIn(String incident) {
        List<Draft> out = new ArrayList<>();
        for (Draft d : drafts.values()) {
            Casualty c = store.get(d.uid);
            if (incident == null || incident.equals((c == null ? d.shown() : c).incident)) out.add(d);
        }
        return out;
    }

    private interface DraftIo { void on(SqliteCardStorage db) throws Exception; }

    /** Changes the stored drafts on the storage thread, in the order asked for. */
    private void draftIo(final DraftIo change) {
        final SqliteCardStorage db = storage;
        if (db == null) return;
        onIo(() -> {
            // Removed with everything else meanwhile: opening it again would bring the file back.
            if (storage != db) return;
            try { change.on(db); } catch (Exception e) { Log.e(TAG, "could not store a draft", e); }
        });
    }

    /**
     * Debug: every stored card as uid, kind and the SHA-256 of its event, sorted by uid, to prove
     * a card's event unchanged. Empty when this run keeps files.
     */
    List<String> storedHashes() throws Exception {
        List<String> out = new ArrayList<>();
        SqliteCardStorage db = storage;
        if (db == null) return out;
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        for (CardStorage.Row r : db.loadAll()) {
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest(r.event.getBytes(StandardCharsets.UTF_8))) hex.append(String.format("%02x", b));
            out.add(r.uid + " " + r.kind + " " + hex);
        }
        java.util.Collections.sort(out);
        return out;
    }

    /** Whether this run keeps the cards in the database. */
    boolean usesDatabase() { return storage != null; }

    /** The rest of {@link #start()}, on the UI thread once the cards are loaded. */
    private void finishStart() {
        if (!started) return;
        link = new ServerLink();
        // A link already up does not report itself; look once ATAK has had time to connect.
        MapView.getMapView().postDelayed(flushIfConnected, 2 * FLUSH_DELAY_MS);
        scheduleDigest(2 * FLUSH_DELAY_MS + DIGEST_AFTER_FLUSH_MS + jitter.nextInt(DIGEST_START_JITTER_MS), "start");
        prefs().registerOnSharedPreferenceChangeListener(catchUpListener);
        // Markers ATAK already holds get their status icon. Only the icon: their card may be an
        // older copy, which is not merged here.
        MapView.getMapView().postDelayed(iconSweep, 400);
        MapView.getMapView().postDelayed(iconSweep, 2500);
        // ATAK does not keep markers that came over the network across a restart: put back the
        // marker of every stored card that has none, once ATAK has restored what it keeps.
        MapView.getMapView().postDelayed(startRestore, RESTORE_DELAY_MS);
        if (BuildConfig.DEBUG) { debug = new DebugCommands(this); debug.register(); }
        changed();
    }

    private final Runnable startRestore = new Runnable() {
        @Override public void run() {
            if (!started) return;
            queueRestoreMarkers();
        }
    };

    private void queueRestoreMarkers() {
        java.util.concurrent.ExecutorService ex = markerExecutor;
        if (!started || ex == null || ex.isShutdown() || !restoreQueued.compareAndSet(false, true)) return;
        try {
            ex.execute(() -> {
                restoreQueued.set(false);
                if (started) restoreMarkers();
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            restoreQueued.set(false);
        }
    }

    /** Whether the stored cards have been read; until then the list may be incomplete. */
    boolean loaded() {
        synchronized (whileLoading) { return loaded; }
    }

    private boolean loaded;
    /** Events that arrived while the cards were loading; run once they are, on the loader thread. */
    private final List<Runnable> whileLoading = new ArrayList<>();

    /** Holds {@code r} until the cards are loaded and returns true; returns false when they already are. */
    private boolean whenLoaded(Runnable r) {
        synchronized (whileLoading) {
            if (loaded) return false;
            whileLoading.add(r);
            return true;
        }
    }

    /**
     * As {@link #whenLoaded(Runnable)} for an event about a marker. Such an event reads the marker
     * as it is when it is handled, so only the last one held for a marker is kept: ATAK sends many
     * for one marker while it starts.
     */
    private boolean whenLoaded(String uid, Runnable r) {
        synchronized (whileLoading) {
            if (loaded) return false;
            Runnable was = markerEvents.put(uid, r);
            if (was != null) whileLoading.remove(was);
            whileLoading.add(r);
            return true;
        }
    }

    /** The marker event held for each uid; see {@link #whenLoaded(String, Runnable)}. */
    private final Map<String, Runnable> markerEvents = new HashMap<>();

    /** Gives every casualty marker on the map its status icon, in one pass over the map. */
    private final Runnable iconSweep = new Runnable() {
        @Override public void run() {
            if (!started) return;
            long begin = SystemClock.uptimeMillis();
            int n = 0;
            try {
                for (MapItem mi : MapView.getMapView().getRootGroup().deepFindItems("type", CotCodec.TYPE_CASUALTY)) {
                    if (!isCasualtyUid(mi.getUID()) || store.get(mi.getUID()) == null) continue;
                    watch(mi, true);
                    applyIcon(mi, true);
                    n++;
                }
            } catch (Exception e) {
                Log.e(TAG, "could not set marker icons", e);
            }
            if (BuildConfig.DEBUG) Log.d(TAG, "icon sweep: " + n + " markers in " + (SystemClock.uptimeMillis() - begin) + " ms");
        }
    };

    /**
     * Show cards that give no nationality with this choice, the device's default nationality.
     * Cards already loaded are shown again with it. An earlier version's card was stored with the
     * default in force when it arrived and keeps it.
     */
    void setMissingNationality(int index) {
        Nationalities.setMissing(index);
        if (!started) return;
        boolean any = false;
        for (Map.Entry<String, Summary> e : summaries.entrySet()) {
            Summary sum = e.getValue();
            if (!sum.nationalityMissing || sum.casualty == null) continue;
            // Reading a summary applies the default in force: read it again.
            Summary again = Summary.decode(sum.encode());
            if (again == null) continue;
            summaries.put(e.getKey(), again);
            store.putLocal(again.casualty);
            any = true;
        }
        if (any) changed();
    }

    /** Run {@link #onAnyChange} and {@link #onCardsChange} on the UI thread. */
    private void changed() {
        mapRuleChanged();
        final Runnable r = onAnyChange, l = onCardsChange;
        if (r != null) postToMap(r, 0);
        if (l != null) postToMap(l, 0);
    }

    /** Runs {@code r} on the UI thread; for other threads, which can still be at work when ATAK has closed its map. */
    private static void postToMap(Runnable r, long delay) {
        MapView mv = MapView.getMapView();
        if (mv != null) mv.postDelayed(r, delay);
    }

    void stop() {
        if (!started) return;
        started = false;
        running.set(false);
        markerSeen.clear();
        oldCopySeen.clear();
        CommsMapComponent.getInstance().removeOnCotEventListener(this);
        MapEventDispatcher med = MapView.getMapView().getMapEventDispatcher();
        med.removeMapEventListener(MapEvent.ITEM_ADDED, iconListener);
        med.removeMapEventListener(MapEvent.ITEM_REFRESH, iconListener);
        med.removeMapEventListener(MapEvent.ITEM_REMOVED, iconListener);
        // Nothing posted earlier may reach the UI of a stopped plugin.
        MapView mv = MapView.getMapView();
        mv.removeCallbacks(requestsChanged);
        mv.removeCallbacks(flushIfConnected);
        mv.removeCallbacks(flush);
        mv.removeCallbacks(digestTimer);
        prefs().unregisterOnSharedPreferenceChangeListener(catchUpListener);
        mv.removeCallbacks(answerPacer);
        synchronized (answers) { answers.clear(); }
        mv.removeCallbacks(iconSweep);
        mv.removeCallbacks(startRestore);
        mv.removeCallbacks(runCompact);
        mv.removeCallbacks(clearRestored);
        mv.removeCallbacks(updateMapShown);
        mapRulePendingSince = 0;
        if (link != null) { link.dispose(); link = null; }
        if (debug != null) { debug.unregister(); debug = null; }
        if (markerExecutor != null) { markerExecutor.shutdownNow(); markerExecutor = null; }
        restoreQueued.set(false);
        if (ioExecutor != null) {
            ioExecutor.shutdown();
            try {
                if (!ioExecutor.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS))
                    Log.w(TAG, "background storage tasks did not finish before stop");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ioExecutor = null;
        }
        // Closed, not dropped: a write still under way opens it again rather than writing a file.
        SqliteCardStorage db = storage;
        if (db != null) db.close();
        synchronized (watched) {
            for (PointMapItem p : watched.keySet()) p.removeOnPointChangedListener(moveListener);
            watched.clear();
        }
        synchronized (pendingMoves) {
            for (Runnable r : pendingMoves.values()) mv.removeCallbacks(r);
            pendingMoves.clear();
        }
        synchronized (pendingRemovals) {
            for (Runnable r : pendingRemovals.values()) mv.removeCallbacks(r);
            pendingRemovals.clear();
        }
        synchronized (resends) {
            for (Runnable r : resends.values()) mv.removeCallbacks(r);
            resends.clear();
        }
        synchronized (pendingIcons) {
            for (Runnable r : pendingIcons.values()) mv.removeCallbacks(r);
            pendingIcons.clear();
        }
        onRemoteChange = null;
        onAnyChange = null;
        onCardsChange = null;
        onRequestsChange = null;
        onPhotos = null;
    }

    /**
     * Drop a pending read of a moved marker: the marker is taking in another card, and its place
     * then is where that card's sender had it, not a move (see {@link #receive}).
     */
    private void cancelMove(String uid) {
        Runnable r;
        synchronized (pendingMoves) { r = pendingMoves.remove(uid); }
        if (r != null) {
            MapView.getMapView().removeCallbacks(r);
            Log.d(TAG, "move of " + uid + " not read: another card arrived with it");
        }
    }

    /** Start or stop watching where a casualty marker is; see {@link #moveListener}. */
    private void watch(MapItem item, boolean on) {
        if (!(item instanceof PointMapItem) || !isCasualtyUid(item.getUID())) return;
        PointMapItem p = (PointMapItem) item;
        synchronized (watched) {
            if (on && watched.put(p, Boolean.TRUE) == null) {
                p.addOnPointChangedListener(moveListener);
                Log.d(TAG, "watching marker " + p.getUID());
            } else if (!on && watched.remove(p) != null) {
                p.removeOnPointChangedListener(moveListener);
                Log.d(TAG, "no longer watching marker " + p.getUID());
            }
        }
    }

    /** Casualty markers carry our UID prefix; 9-line markers keep the stock CASEVAC icon. */
    static boolean isCasualtyUid(String uid) {
        return uid != null && uid.startsWith("CASKIT-") && !uid.startsWith("CASKIT-9L-");
    }

    /**
     * The radial menu with "open request" on a 9-line marker, whoever made the request; ATAK's own
     * when the plugin could not build it. Set again on every event, as ATAK may rebuild the marker.
     * The meta stays on this device: it is not part of the CoT ATAK sends for the marker.
     */
    private static void applyRequestMenu(MapItem item) {
        if (!(item instanceof Marker) || item.getGroup() == null) return;
        String menu = CasualtyMenu.xml(CotCodec.TYPE_NINE_LINE);
        if (menu != null && !menu.equals(item.getMetaString("menu", null))) item.setMetaString("menu", menu);
    }

    private void applyIcon(MapItem item, boolean force) {
        if (!(item instanceof Marker) || !isCasualtyUid(item.getUID())) return;
        Casualty c = store.get(item.getUID());
        if (c == null) return;
        // The radial menu with "open card"; ATAK's own when the plugin could not build it.
        String menu = CasualtyMenu.xml(CotCodec.TYPE_CASUALTY);
        if (menu != null && !menu.equals(item.getMetaString("menu", null))) item.setMetaString("menu", menu);
        String key = MarkerIcons.key(c);
        if (!force && key.equals(item.getMetaString(META_ICON, ""))) return;
        Marker m = (Marker) item;
        // Stop ATAK from replacing the icon with the plain spot-marker dot.
        m.setMetaBoolean("adapt_marker_icon", false);
        m.setIcon(new Icon.Builder().setImageUri(Icon.STATE_DEFAULT, MarkerIcons.uri(c))
                .setSize(MarkerIcons.DISPLAY, MarkerIcons.DISPLAY).build());
        m.setMetaString(META_ICON, key);
    }

    /** Per uid, the pending delayed icon refresh; cancelled on {@link #stop()}. */
    private final Map<String, Runnable> pendingIcons = new HashMap<>();

    /**
     * Re-apply the icon after a card was saved or received. ATAK builds the marker from the CoT
     * shortly after dispatch and may reset the icon while doing so, hence the two delayed passes.
     */
    private void refreshIcon(final String uid) {
        final MapView mv = MapView.getMapView();
        Runnable r = new Runnable() {
            private int pass;
            @Override public void run() {
                if (!started) return;
                try {
                    long t0 = System.nanoTime();
                    MapItem mi = mv.getRootGroup().deepFindUID(uid);
                    if (BuildConfig.DEBUG) Log.d(TAG, "deepFindUID " + uid + " in " + (System.nanoTime() - t0) / 1000 + " us");
                    if (mi != null) { watch(mi, true); applyIcon(mi, true); }
                } catch (Exception e) {
                    Log.e(TAG, "could not refresh marker icon", e);
                }
                if (++pass >= 2) {
                    synchronized (pendingIcons) { if (pendingIcons.get(uid) == this) pendingIcons.remove(uid); }
                }
            }
        };
        Runnable old;
        synchronized (pendingIcons) { old = pendingIcons.put(uid, r); }
        if (old != null) mv.removeCallbacks(old);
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

    /** This device in the cards it edits: short, stable, and not the callsign, which people change. */
    String device() {
        String uid = MapView.getDeviceUid();
        if (uid == null || uid.isEmpty()) uid = "unknown";
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(uid.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 5; i++) sb.append(String.format(java.util.Locale.US, "%02x", h[i]));
            return sb.toString();
        } catch (Exception e) {
            return uid.replaceAll("[^A-Za-z0-9]", "");
        }
    }

    /** The card as stored now; a casualty from an older version is taken over, a new one starts empty. */
    private Card current(String uid) {
        Card card = cards.get(uid);
        if (card != null) return card;
        Casualty old = store.get(uid);
        return old == null ? new Card(uid) : CardBridge.fromLegacy(old);
    }

    /** A copy of the card as it is now, for a screen to open on and hand back to {@link #save}. */
    Card snapshot(String uid) {
        // Warm the LRU cache outside Repo's monitor so a SQLite read does not block concurrent merges.
        cards.get(uid);
        synchronized (this) { return current(uid).copy(); }
    }

    /** {@link Digest#state} from the card's in-memory summary, or null when not a merged card. */
    Integer summaryState(String uid) {
        Summary sum = summaries.get(uid);
        return sum != null && sum.merges ? sum.state : null;
    }

    /** The card was written by a newer plugin version: shown as it describes itself, never merged. */
    synchronized boolean isNewer(String uid) { return newer.contains(uid); }

    /** The casualty was sent by a 0.6.1 device: shown as it came, read-only. */
    synchronized boolean isReceivedOld(String uid) { return receivedOld.contains(uid); }

    /** Shown as it came and never edited here: a newer version's card or a 0.6.1 casualty. */
    synchronized boolean isReadOnly(String uid) { return newer.contains(uid) || receivedOld.contains(uid); }

    /** Logs and returns true when {@code uid} may not be changed here; see {@link #isReadOnly}. */
    private boolean refused(String uid) {
        if (!isReadOnly(uid)) return false;
        Log.w(TAG, "not changing read-only card " + uid);
        return true;
    }

    /** Names of what people have to settle on a card: fields, {@code status} and {@code precedence}. */
    synchronized List<String> conflicts(String uid) {
        Card card = cards.get(uid);
        return card == null ? new ArrayList<String>() : Summary.conflicts(card);
    }

    /** Whether {@link #conflicts} has anything, from the card's summary: for the list, without decoding the card. */
    boolean hasConflicts(String uid) {
        Summary sum = summaries.get(uid);
        return sum != null && sum.conflict;
    }

    /** The casualties on this device still held as an earlier version holds them, without a card that merges. */
    private List<Casualty> oldFormat() {
        java.util.Set<String> skip = new java.util.HashSet<>(newer);
        skip.addAll(receivedOld);
        return CardBridge.oldFormat(store.sorted(), cards.keySet(), skip);
    }

    synchronized int oldFormatCount() { return oldFormat().size(); }

    /**
     * Turn every casualty an earlier version left here into a card that merges, as editing it
     * would. Only this device changes: nothing is sent, and another device that converts the same
     * casualty arrives at the same card. Returns how many were converted.
     */
    int convertOldFormat() { return convertOldFormat(""); }

    /** As {@link #convertOldFormat()}, for the casualties whose uid starts with {@code prefix} only. */
    int convertOldFormat(String prefix) {
        List<Card> done = new ArrayList<>();
        synchronized (this) {
            for (Casualty c : oldFormat()) {
                if (!c.uid.startsWith(prefix)) continue;
                Card card = CardBridge.fromLegacy(c);
                cards.put(c.uid, card);
                done.add(card);
            }
        }
        for (Card card : done) commit(card, false);
        Log.i(TAG, "converted " + done.size() + " casualties of an earlier version to cards");
        return done.size();
    }

    /**
     * Teams casualties on this device were handed over to, the latest first, leaving out those in
     * {@code except}. Reads the cards held here only; a casualty of an earlier version is not
     * turned into a card for it.
     */
    synchronized List<String> recentHandoverTeams(int max, List<String> except) {
        return Summary.recent(summaries.values(), "to", max, except);
    }

    /** As {@link #recentHandoverTeams}, for the places of the handovers. */
    synchronized List<String> recentHandoverPlaces(int max, List<String> except) {
        return Summary.recent(summaries.values(), "at", max, except);
    }

    /** The team the casualty was last handed over to; empty when it never was. */
    String handedTo(String uid) {
        Summary sum = summaries.get(uid);
        return sum == null ? "" : sum.handedTo;
    }

    /**
     * Whether the latest handover on the card was made on this device, so the casualty has gone
     * to another team. When someone hands it over again later, it no longer counts as mine.
     */
    boolean handedOverByMe(String uid) {
        Summary sum = summaries.get(uid);
        return sum != null && !sum.handedBy.isEmpty() && sum.handedBy.equals(device());
    }

    /**
     * Debug: makes every stored card's summary again from its event and compares it with the one
     * stored. Returns the uids that differ or cannot be read; empty when every summary is right.
     */
    List<String> verifySummaries() throws Exception {
        List<String> bad = new ArrayList<>();
        SqliteCardStorage db = storage;
        if (db == null) return bad;
        for (CardStorage.Row r : db.loadAll()) {
            Summary again = Summary.fromEvent(r.kind, r.event);
            if (again == null || !again.encode().equals(r.summary)) bad.add(r.uid);
        }
        return bad;
    }

    /** Debug: drops every stored summary, so the next start makes them all again from the events. */
    void dropSummaries() {
        SqliteCardStorage db = storage;
        if (db != null) db.clearSummaries();
    }

    /** Debug: how many cards are held in memory and decoded from the database. */
    String cacheStats() { return cards.stats(); }

    /**
     * Hand a casualty over to another team and tell everyone. {@code seen} is the card whose
     * handovers the screen showed; the new one replaces those, so two teams that take a casualty
     * over at the same time both stay on the card until someone hands it over again.
     * Returns false if there is no such card or sending failed.
     */
    boolean handOver(String uid, String toTeam, String atPlace, Card seen) { return handOver(uid, toTeam, atPlace, null, seen); }

    /**
     * As {@link #handOver(String, String, String, Card)}; {@code toUid} names the receiving device
     * when the team was picked from the ATAK contacts, null when it was typed.
     */
    boolean handOver(String uid, String toTeam, String atPlace, String toUid, Card seen) {
        Card card;
        synchronized (this) {
            if (store.get(uid) == null || refused(uid)) return false;
            card = current(uid);
            card.handOver(device(), System.currentTimeMillis(), toTeam, atPlace == null || atPlace.isEmpty() ? null : atPlace,
                    toUid == null || toUid.isEmpty() ? null : toUid, seen);
            card.callsign(device(), callsign());
            cards.put(uid, card);
        }
        return commit(card, true);
    }

    /**
     * Save what a screen changed and optionally send it to the team. {@code seen} is the card the
     * screen opened on, from {@link #snapshot}. The changes are applied to the card as it is now,
     * so what arrived while the screen was open is kept. Returns false if sending failed.
     */
    boolean save(Casualty c, Card seen, boolean send) { return save(c, seen, send, java.util.Collections.<String, String>emptyMap()); }

    /**
     * As {@link #save(Casualty, Card, boolean)}, also settling the conflicts the user settled on the
     * screen by picking one of the values ({@link CardBridge#applyEdit} with picks).
     */
    boolean save(Casualty c, Card seen, boolean send, Map<String, String> picks) {
        Card card;
        synchronized (this) {
            if (refused(c.uid)) return false;
            card = current(c.uid);
            Casualty shown = CardBridge.project(seen);
            if (store.get(c.uid) != null) {
                // The screens do not edit the position. It changes only when the user dragged the
                // marker, which shows as a marker away from where the card says it is.
                Casualty at = CardBridge.project(card);
                c.lat = at.lat; c.lon = at.lon;
                pullPointFromMap(c);
                boolean dragged = Math.abs(c.lat - at.lat) > 1e-6 || Math.abs(c.lon - at.lon) > 1e-6;
                if (!dragged) { c.lat = shown.lat; c.lon = shown.lon; }
                c.hae = shown.hae;
            }
            CardBridge.applyEdit(card, seen, c, device(), callsign(), System.currentTimeMillis(), picks);
            cards.put(card.uid, card);
        }
        return commit(card, send);
    }

    /** Show, store and send a card after a local edit. */
    private boolean commit(Card card, boolean send) {
        String xml = CardCot.toCot(card, System.currentTimeMillis(), STALE_MS);
        Summary sum = Summary.of(card);
        persist(card.uid, CardStorage.Kind.CRDT, xml, sum);
        boolean ok;
        if (card.isVoided()) {
            store.remove(card.uid);
            ok = publishExternal(xml, send);
            removeMarker(card.uid);
        } else {
            store.putLocal(sum.casualty);
            ok = publish(xml, send);
            refreshIcon(card.uid);
        }
        if (ok && send) logSent(card.uid);
        // Sent with all we hold: an answer still waiting is not needed. (Reading the marker back
        // did this before it was skipped; see markerSeen.)
        if (ok && send) cancelResend(card.uid);
        changed();
        return ok;
    }

    /** The plugin's own status change when a 9-line lists the card. Never moves the status back. */
    void markRequested(String uid) {
        Card card;
        synchronized (this) {
            if (store.get(uid) == null || refused(uid)) return;
            card = current(uid);
            if (card.assessAuto(device(), System.currentTimeMillis(), Tccc.Status.EVAC_REQUESTED) == null) return;
            card.callsign(device(), callsign());
            cards.put(uid, card);
        }
        commit(card, true);
    }

    /** The card was taken out of its last request: back on scene, unless a person said otherwise since. */
    void markReleased(String uid) {
        Card card;
        synchronized (this) {
            if (store.get(uid) == null || refused(uid)) return;
            card = current(uid);
            if (card.status() != Tccc.Status.EVAC_REQUESTED) return;
            long now = System.currentTimeMillis();
            // A status an older version or a person set has no automatic assessment to undo.
            if (!card.revertAutoRequested(device(), now)) card.assess(device(), now, Card.WHAT_STATUS, Tccc.Status.ACTIVE.name());
            card.callsign(device(), callsign());
            cards.put(uid, card);
        }
        commit(card, true);
    }

    /**
     * Withdraw a card for everyone: it leaves the list and the map here and on every device with
     * this version, and an old copy sent later does not bring it back. Devices without the plugin
     * keep the marker until it goes stale.
     */
    void withdraw(String uid) {
        Card card;
        synchronized (this) {
            if (refused(uid)) return;
            card = current(uid);
            card.voidCard(device(), System.currentTimeMillis(), "withdrawn");
            card.callsign(device(), callsign());
            cards.put(uid, card);
        }
        dropDraft(uid);
        commit(card, true);
    }

    /** Remove a card from this device and take its marker off the map. Other devices keep their copy. */
    void delete(String uid) {
        forget(uid);
        changed();
    }

    /** Take a card's marker off the map once ATAK is done with it; see {@link #REMOVE_SETTLE_MS}. */
    private void removeMarker(final String uid) {
        final MapView mv = MapView.getMapView();
        if (mv == null) return;
        Runnable r = new Runnable() {
            @Override public void run() {
                synchronized (pendingRemovals) { if (pendingRemovals.get(uid) == this) pendingRemovals.remove(uid); else return; }
                MapItem mi = mv.getRootGroup().deepFindUID(uid);
                Log.d(TAG, "removing marker " + uid + ": " + (mi == null ? "not on the map" : "item " + System.identityHashCode(mi)));
                if (mi != null) mi.removeFromGroup();
            }
        };
        Runnable old;
        synchronized (pendingRemovals) { old = pendingRemovals.put(uid, r); }
        if (old != null) mv.removeCallbacks(old);
        mv.postDelayed(r, REMOVE_SETTLE_MS);
    }

    /**
     * Remove every card of one incident, or every card when {@code incident} is null, from this
     * device only, as {@link #delete} does for one card. 9-line requests on the map are kept.
     * Returns how many cards were removed.
     */
    int deleteIncident(String incident) {
        List<String> uids = new ArrayList<>();
        for (Casualty c : store.sorted()) if (incident == null || incident.equals(c.incident)) uids.add(c.uid);
        for (Draft d : draftsIn(incident)) dropDraft(d.uid);
        forgetAll(uids, true);
        if (!uids.isEmpty()) changed();
        return uids.size();
    }

    /** Debug: removes from this device every card whose uid starts with {@code prefix}, as {@link #delete}. */
    int deletePrefix(String prefix) {
        java.util.Set<String> found = new java.util.LinkedHashSet<>();
        for (Casualty c : store.sorted()) if (c.uid.startsWith(prefix)) found.add(c.uid);
        for (String u : drafts.keySet()) if (u.startsWith(prefix)) dropDraft(u);
        synchronized (this) { for (String u : cards.keySet()) if (u.startsWith(prefix)) found.add(u); }
        List<String> uids = new ArrayList<>(found);
        forgetAll(uids, true);
        if (!uids.isEmpty()) changed();
        return uids.size();
    }

    /**
     * {@link #forget} for many cards, with one database write and one send log write, so removing
     * thousands does not hold up the UI thread. {@code stored}: also remove their stored events.
     */
    private void forgetAll(List<String> uids, boolean stored) {
        if (uids.isEmpty()) return;
        final List<String> toDelete = new ArrayList<>(uids);
        if (stored) synchronized (deleteLock) { pendingDeletes.addAll(toDelete); }
        final java.util.Set<String> lost = new java.util.HashSet<>();
        for (String uid : toDelete) lost.addAll(forgetHere(uid, false));
        removeMarkers(toDelete);
        final SqliteCardStorage db = storage;
        Runnable io = () -> {
            try {
                if (stored) {
                    List<String> actual = new ArrayList<>();
                    synchronized (deleteLock) {
                        for (String uid : toDelete) if (pendingDeletes.contains(uid)) actual.add(uid);
                        if (!actual.isEmpty()) {
                            if (db != null) {
                                try { db.removeAll(actual); } catch (Exception e) { Log.e(TAG, "could not delete saved cards", e); }
                            } else {
                                for (String uid : actual) {
                                    File f = new File(dir, safe(uid) + ".cot");
                                    if (IOProviderFactory.exists(f)) IOProviderFactory.delete(f);
                                }
                            }
                            pendingDeletes.removeAll(actual);
                        }
                    }
                    if (!actual.isEmpty() && db != null) compactLater();
                }
                // Read the send log at execution time so a newer write is never overwritten.
                saveSendLog();
            } finally {
                if (!running.get() && db != null) db.close();
            }
        };
        onIo(io);
        // After the cards: stopped in between, a card must not come back without its photos.
        checkPhotos(lost);
    }

    /** Wait before compacting so startup or an interactive burst is not stalled by SQLite maintenance. */
    private static final long COMPACT_DELAY_MS = 30_000L;

    private final Runnable runCompact = new Runnable() {
        @Override public void run() {
            if (!started) return;
            final SqliteCardStorage db = storage;
            if (db == null) return;
            new Thread(() -> {
                try {
                    long t = android.os.SystemClock.uptimeMillis();
                    long[] r = db.compactIfWorth(running);
                    if (r != null) Log.i(TAG, "compacted the card database from " + r[0] + " to " + r[1] + " bytes in "
                            + (android.os.SystemClock.uptimeMillis() - t) + " ms");
                } catch (Exception e) {
                    Log.w(TAG, "could not compact the card database", e);
                }
            }, "casualtykit-compact").start();
        }
    };

    /** After many cards were removed, gives their space in the database back, off the UI thread. */
    private void compactLater() {
        MapView mv = MapView.getMapView();
        if (mv == null || storage == null || !started) return;
        mv.removeCallbacks(runCompact);
        mv.postDelayed(runCompact, COMPACT_DELAY_MS);
    }

    /**
     * Full removal (Settings, after two confirmations): every card on this device, withdrawn ones
     * included, the send log, the card database, the photos and the files kept in {@link #MIGRATED}. Their
     * markers leave the map, as for {@link #delete}. Nothing is sent. The rest of the run keeps
     * files; the next start makes a new database. {@code onDone}, if non-null, runs on the UI
     * thread once disk removal has finished, with the number of cards removed.
     */
    interface IntCallback { void onDone(int count); }

    void removeEverything(final IntCallback onDone) {
        java.util.Set<String> uids = new java.util.LinkedHashSet<>();
        for (Casualty c : store.sorted()) uids.add(c.uid);
        synchronized (this) { uids.addAll(cards.keySet()); }
        final int count = uids.size();
        // Record the wipe before returning so an interrupted wipe finishes on the next start.
        final long wipeAt = System.currentTimeMillis();
        final File marker = new File(dir, WIPE_MARKER);
        write(marker, String.valueOf(wipeAt));
        for (String uid : uids) forgetHere(uid, false);
        removeMarkers(uids);
        synchronized (this) { cards.clear(); newer.clear(); receivedOld.clear(); }
        summaries.clear();
        unreadable.clear();
        drafts.clear();
        photosOfUnread.clear();
        photosOfUnreadDrafts.clear();
        photos.releaseAll();
        photosKnown = true;
        final AttachmentStore files = photos;
        final SqliteCardStorage db = storage;
        storage = null;
        // Files from now on; every card left in memory is held there.
        cards.setLoader(null);
        // Empty: nothing is written until a card is sent again, so no send log file is left behind.
        sendLog = new SendLog();
        Runnable wipeIo = () -> {
            synchronized (deleteLock) {
                pendingDeletes.clear();
                if (db != null) {
                    try { db.removeAll(); } catch (Exception e) { Log.e(TAG, "could not empty the card database", e); }
                    db.close();
                }
                wipeStorageFiles(wipeAt, true);
                cardsWiped(wipeAt);
            }
            // Not under that lock: a card saved now would wait on the UI thread until all photos are gone.
            wipeFiles(files, wipeAt, () -> {
                Log.i(TAG, "removed all card data: " + count + " cards");
                if (onDone != null) postToMap(() -> onDone.onDone(count), 0);
            });
        };
        java.util.concurrent.ExecutorService ex = ioExecutor;
        if (ex != null && !ex.isShutdown()) {
            try { ex.execute(wipeIo); changed(); return; } catch (java.util.concurrent.RejectedExecutionException ignored) { }
        }
        wipeIo.run();
        changed();
    }

    /** Finishes a full removal interrupted by a crash or force-stop before loading any cards. */
    private void finishPendingWipe() {
        File marker = new File(dir, WIPE_MARKER);
        if (!IOProviderFactory.exists(marker)) return;
        long wipeAt = Long.MAX_VALUE;
        try { wipeAt = Long.parseLong(read(marker).trim()); } catch (Exception ignored) { }
        wipeStorageFiles(wipeAt, false);
        cardsWiped(wipeAt);
        Log.i(TAG, "finished pending full removal from an earlier run");
    }

    /** From here on only {@link #wipeFiles} is left to finish. */
    private void cardsWiped(long wipeAt) {
        write(new File(dir, WIPE_FILES_MARKER), String.valueOf(wipeAt));
        File marker = new File(dir, WIPE_MARKER);
        if (IOProviderFactory.exists(marker)) IOProviderFactory.delete(marker);
    }

    /**
     * The rest of a full removal an earlier run did not come to the end of, once the cards of this one
     * are read, as they may have such a photo again. When they could not be, a later start does it.
     */
    private void finishWipeOfFiles() {
        File marker = new File(dir, WIPE_FILES_MARKER);
        if (!photosKnown || !IOProviderFactory.exists(marker)) return;
        final long wipeAt = wipeTime(marker);
        final AttachmentStore files = photos;
        onIo(() -> wipeFiles(files, wipeAt, () -> Log.i(TAG, "that was left of an earlier run")));
    }

    /** Deletes {@link #MIGRATED} and the photos of a full removal. Storage thread. */
    private void wipeFiles(AttachmentStore files, long wipeAt, final Runnable then) {
        if (files != photos) return;
        final File kept = new File(dir, MIGRATED);
        File[] old = IOProviderFactory.exists(kept) ? IOProviderFactory.listFiles(kept) : null;
        final AttachmentStore.Deletion d = files.wipe(wipeAt, old == null ? java.util.Collections.<File>emptyList() : java.util.Arrays.asList(old));
        inTurns(d, () -> {
            File[] left = IOProviderFactory.exists(kept) ? IOProviderFactory.listFiles(kept) : null;
            if (left != null && left.length == 0) IOProviderFactory.delete(kept);
            Log.i(TAG, "removed the files of a full removal, " + d.gone.shas.size() + " photos; lock held " + d.cost());
            File marker = new File(dir, WIPE_FILES_MARKER);
            // Not that of another full removal, begun meanwhile.
            if (IOProviderFactory.exists(marker) && wipeTime(marker) == wipeAt) IOProviderFactory.delete(marker);
            then.run();
        });
    }

    /** When the full removal began that this marker is of. */
    private static long wipeTime(File marker) {
        try { return Long.parseLong(read(marker).trim()); } catch (Exception e) { return IOProviderFactory.lastModified(marker); }
    }

    /**
     * Deletes the card database, the send log and {@code .cot} files in {@link #dir}; the rest is for {@link #wipeFiles}.
     * When {@code keepLive} is true, any {@code .cot} belonging to a card saved after the wipe began
     * (present in {@link #summaries}) is spared; during startup recovery, files newer than {@code wipeAt}
     * are spared.
     */
    private void wipeStorageFiles(long wipeAt, boolean keepLive) {
        try {
            for (String end : new String[] { "", "-journal", "-wal", "-shm" }) {
                File f = new File(dir, DB_NAME + end);
                if (IOProviderFactory.exists(f)) IOProviderFactory.delete(f);
            }
            java.util.Set<String> liveFiles = new java.util.HashSet<>();
            if (keepLive) for (String uid : summaries.keySet()) liveFiles.add(safe(uid) + ".cot");
            File[] list = IOProviderFactory.listFiles(dir);
            if (list != null) for (File f : list) {
                String name = f.getName();
                if (IOProviderFactory.isDirectory(f)) continue;
                if (name.equals(SEND_LOG)) {
                    if (!keepLive && IOProviderFactory.lastModified(f) > wipeAt) continue;
                    IOProviderFactory.delete(f);
                } else if (name.endsWith(".cot")) {
                    if (keepLive ? liveFiles.contains(name) : IOProviderFactory.lastModified(f) > wipeAt) continue;
                    IOProviderFactory.delete(f);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "could not remove all card data", e);
        }
    }

    private void forget(String uid) {
        java.util.Set<String> lost = forgetHere(uid, true);
        unpersist(uid);
        saveSendLog();
        checkPhotos(lost);
    }

    /**
     * {@link #forget} without the stored event and the send log write. {@code marker}: also take its
     * marker off the map now; false when the caller does it for many at once. Returns the photos it
     * had, to be checked once the stored event is gone.
     */
    private java.util.Set<String> forgetHere(String uid, boolean marker) {
        synchronized (this) { cards.remove(uid); newer.remove(uid); receivedOld.remove(uid); }
        Summary was = summaries.remove(uid);
        java.util.Set<String> lost = was == null ? new java.util.HashSet<>() : was.photos();
        java.util.Set<String> named = photosOfUnread.remove(uid);
        if (named != null) lost.addAll(named);
        dropDraft(uid);
        markerSeen.remove(uid);
        oldCopySeen.remove(uid);
        sendLog.forget(uid);
        store.remove(uid);
        // Removed now; a removal still waiting could take a later copy's marker.
        Runnable pending;
        synchronized (pendingRemovals) { pending = pendingRemovals.remove(uid); }
        if (pending != null) MapView.getMapView().removeCallbacks(pending);
        if (!marker) return lost;
        MapItem mi = MapView.getMapView().getRootGroup().deepFindUID(uid);
        if (mi != null) mi.removeFromGroup();
        return lost;
    }

    /** Markers taken off the map per pass of the UI thread; see {@link #removeMarkers}. */
    private static final int REMOVE_BATCH = 200;

    /**
     * Takes the markers of these cards off the map: one look over the map instead of a lookup per
     * card, and a few hundred per pass of the UI thread, so removing thousands does not freeze it.
     */
    private void removeMarkers(final java.util.Collection<String> uids) {
        if (uids.isEmpty()) return;
        final MapView mv = MapView.getMapView();
        mv.post(new Runnable() {
            @Override public void run() {
                java.util.Set<String> gone = new java.util.HashSet<>(uids);
                final List<MapItem> items = new ArrayList<>();
                for (MapItem mi : mv.getRootGroup().deepFindItems("type", CotCodec.TYPE_CASUALTY)) if (gone.contains(mi.getUID())) items.add(mi);
                final long begin = SystemClock.uptimeMillis();
                Runnable step = new Runnable() {
                    int next;
                    @Override public void run() {
                        int end = Math.min(items.size(), next + REMOVE_BATCH);
                        for (; next < end; next++) {
                            MapItem mi = items.get(next);
                            // A card made again with this uid meanwhile keeps its marker.
                            if (store.get(mi.getUID()) == null && mi.getGroup() != null) mi.removeFromGroup();
                        }
                        if (next < items.size()) mv.post(this);
                        else Log.i(TAG, "took " + items.size() + " markers off the map in " + (SystemClock.uptimeMillis() - begin) + " ms");
                    }
                };
                step.run();
            }
        });
    }

    // ------------------------------------------------------------------ 9-line requests

    /**
     * Every 9-line request on the map, newest first: ours, other devices' and those made with the
     * stock CASEVAC tool. The map marker is the record, so edits made in the stock 9-line form and
     * requests made on this device are included; nothing is stored separately.
     */
    List<NineLine> requests() {
        List<NineLine> out = requestsNow();
        requestCount = out.size();
        return out;
    }

    /** How many 9-line requests {@link #requests()} would list; -1 until counted again. */
    private volatile int requestCount = -1;

    /**
     * The number of 9-line requests on the map. Counted again only after a request changes: reading
     * a request has ATAK write out its whole event, too slow to repeat on every list redraw.
     */
    int requestCount() {
        int n = requestCount;
        return n >= 0 ? n : requests().size();
    }

    private List<NineLine> requestsNow() {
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
            // Line 1 as MGRS from where the marker is now: a stock request carries no grid, and a
            // marker moved with ATAK's Move button keeps the grid it was sent with.
            String grid = mgrs(n.lat, n.lon);
            if (!grid.isEmpty()) n.locationText = grid;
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
        // The marker ATAK makes from this holds our own card: nothing to read back.
        String key = markerKey(ev);
        if (key != null && isCasualtyUid(ev.getUID())) markerSeen.put(ev.getUID(), key);
        CotMapComponent.getInternalDispatcher().dispatch(ev);
        if (external) CotMapComponent.getExternalDispatcher().dispatch(ev);
        return true;
    }

    /**
     * Debug builds: a 9-line request on this device's map only, not sent. With {@code stock} the
     * CasualtyKit detail is left out, as in a request made with ATAK's own CASEVAC tool.
     */
    boolean putRequestHere(NineLine n, boolean stock) {
        String xml = CotCodec.toCot(n, System.currentTimeMillis(), STALE_MS);
        if (xml == null) return false;
        if (stock) xml = xml.replaceAll("<" + CotCodec.DETAIL_NINE_LINE + "\\b[^>]*?(/>|>.*?</" + CotCodec.DETAIL_NINE_LINE + ">)", "");
        return publish(xml, false);
    }

    /** Send without putting the marker on this device's map, as for a withdrawn card. */
    private boolean publishExternal(String xml, boolean external) {
        CotEvent ev = CotEvent.parse(xml);
        if (ev == null || !ev.isValid()) {
            Log.e(TAG, "generated CoT was rejected by ATAK");
            return false;
        }
        if (external) CotMapComponent.getExternalDispatcher().dispatch(ev);
        return true;
    }

    @Override
    public void onCotEvent(CotEvent ev, Bundle extras) {
        try {
            if (ev != null && Digest.TYPE.equals(ev.getType())) { onDigest(ev); return; }
            if (ev != null && io.github.vipersq.casualtykit.core.PhotoReceipt.TYPE.equals(ev.getType())) {
                PhotoTransfer to = transfer;
                if (to != null) to.receipt(ev);
                return;
            }
            if (ev == null || !CotCodec.TYPE_CASUALTY.equals(ev.getType()) || !carriesCasualty(ev)) return;
            final String xml = ev.toString();
            if (whenLoaded(new Runnable() { @Override public void run() { receive(xml); } })) return;
            receive(xml);
        } catch (Exception e) {
            Log.e(TAG, "failed to handle incoming casualty", e);
        }
    }

    /** How long after start the markers of stored cards are put back; see {@link #restoreMarkers}. */
    private static final long RESTORE_DELAY_MS = 3000;
    /** Markers put back at a time, with a pause between, so ATAK keeps up and the map stays responsive. */
    private static final int RESTORE_BATCH = 50;
    /**
     * Per uid, a digest of the casualty and card elements of the marker this device put back at
     * start. That marker holds what is stored, so reading it again is skipped; any other content
     * on it, e.g. an edit from another device, is read as usual.
     */
    private final Map<String, String> restored = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Per uid, {@link #markerKey} of what the marker held when it was last read or put on the map
     * here. ATAK raises an add and then a refresh for one received event, and a refresh for every
     * event dispatched here; a marker that still holds the same card at the same place has nothing
     * new, so it is not read again (LD7). Cleared when the marker goes or the card is forgotten.
     */
    private final Map<String, String> markerSeen = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Per uid, a digest of the 0.6.1 casualty element last found on the marker of a card held here.
     * ATAK applies a 0.6.1 event to the existing marker: it moves it and adds the old element
     * beside our card, which stays on the marker afterwards. A new element there means a 0.6.1
     * device sent the casualty, which is not taken in; the same one again is left over, and a
     * later move of the marker is read as usual.
     */
    private final Map<String, String> oldCopySeen = new java.util.concurrent.ConcurrentHashMap<>();

    /** True when {@code ev} carries a card, or a casualty as an earlier version wrote it. */
    private static boolean carriesCasualty(CotEvent ev) {
        CotDetail d = ev == null ? null : ev.getDetail();
        return d != null && (d.getFirstChildByName(0, CardCodec.DETAIL) != null
                || d.getFirstChildByName(0, CotCodec.DETAIL_CASUALTY) != null);
    }

    /** {@link #ownDetail} and the point of {@code ev}; null without a casualty element. */
    private static String markerKey(CotEvent ev) {
        String own = ownDetail(ev);
        if (own == null) return null;
        com.atakmap.coremap.cot.event.CotPoint p = ev.getCotPoint();
        return p == null ? own : own + "@" + Math.round(p.getLat() * 1e7) + "," + Math.round(p.getLon() * 1e7);
    }

    /** A digest of the elements of {@code ev} this plugin writes; null without a casualty element. */
    private static String ownDetail(CotEvent ev) {
        if (ev == null || ev.getDetail() == null) return null;
        CotDetail a = ev.getDetail().getFirstChildByName(0, CotCodec.DETAIL_CASUALTY);
        CotDetail b = ev.getDetail().getFirstChildByName(0, CardCodec.DETAIL);
        if (a == null && b == null) return null;
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(((a == null ? "" : a.toString()) + "\u0000" + (b == null ? "" : b.toString())).getBytes("UTF-8"));
            return android.util.Base64.encodeToString(h, android.util.Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Puts the marker of every stored card that is not withdrawn back on this device's map when it
     * has none, from the card's stored event, on this device only. The copy put on the map is dated
     * now, so ATAK does not take it for stale; the stored event is not changed. Runs once per start,
     * off the UI thread, in batches.
     */
    private final Object restoring = new Object();
    /** Whether the markers were put back once this run; after that a change of what the map shows may put more back. */
    private volatile boolean restoredOnce;

    private void restoreMarkers() {
        synchronized (restoring) { restoreMarkersNow(); restoredOnce = true; }
    }

    private void restoreMarkersNow() {
        if (!started) return;
        final MapView mv = MapView.getMapView();
        if (mv == null) return;
        // An earlier pass's guard ends with this one, not while it runs.
        mv.removeCallbacks(clearRestored);
        long begin = SystemClock.uptimeMillis();
        final java.util.Set<String> onMap = new java.util.HashSet<>();
        final java.util.concurrent.CountDownLatch read = new java.util.concurrent.CountDownLatch(1);
        mv.post(new Runnable() {
            @Override public void run() {
                try {
                    for (MapItem mi : mv.getRootGroup().deepFindItems("type", CotCodec.TYPE_CASUALTY)) onMap.add(mi.getUID());
                } finally {
                    read.countDown();
                }
            }
        });
        try {
            if (!read.await(30, java.util.concurrent.TimeUnit.SECONDS)) { Log.w(TAG, "could not list the markers on the map"); return; }
        } catch (InterruptedException e) {
            return;
        }
        List<String> missing = new ArrayList<>();
        int stored = 0;
        for (Map.Entry<String, Summary> e : summaries.entrySet()) {
            if (e.getValue().voided || !isCasualtyUid(e.getKey())) continue;
            stored++;
            // A card the map does not show gets its marker when it is shown.
            if (!onMap.contains(e.getKey()) && showsOnMap(e.getKey())) missing.add(e.getKey());
        }
        int put = 0, failed = 0;
        for (int i = 0; i < missing.size() && started; i++) {
            String uid = missing.get(i);
            try {
                SqliteCardStorage db = storage;
                String xml = db != null ? db.event(uid) : read(new File(dir, safe(uid) + ".cot"));
                CotEvent ev = xml == null ? null : CotEvent.parse(xml);
                if (ev == null || !ev.isValid()) { failed++; continue; }
                // Still ours and not withdrawn meanwhile.
                Summary sum = summaries.get(uid);
                if (sum == null || sum.voided) continue;
                CoordinatedTime now = new CoordinatedTime();
                ev.setTime(now);
                ev.setStart(now);
                ev.setStale(now.addMilliseconds((int) Math.min(Integer.MAX_VALUE, STALE_MS)));
                String own = ownDetail(ev);
                if (own != null) restored.put(uid, own);
                // A card an earlier 0.7 build stored still carries the old element; it is not news.
                String old = oldCopyDigest(ev);
                if (old != null) oldCopySeen.put(uid, old);
                CotMapComponent.getInternalDispatcher().dispatch(ev);
                put++;
            } catch (Exception e) {
                failed++;
                Log.w(TAG, "could not put back the marker of " + uid, e);
            }
            if ((i + 1) % RESTORE_BATCH == 0) {
                try { Thread.sleep(100); } catch (InterruptedException e) { return; }
            }
        }
        if (put == 0 && failed == 0 && restoredOnce) return;
        Log.i(TAG, "put back " + put + " markers of " + stored + " stored cards (" + onMap.size() + " already on the map, "
                + failed + " could not be read) in " + (SystemClock.uptimeMillis() - begin) + " ms");
        // The markers are added shortly after dispatch; after that, every marker event is read as usual.
        mv.removeCallbacks(clearRestored);
        mv.postDelayed(clearRestored, 60_000);
    }

    private final Runnable clearRestored = new Runnable() { @Override public void run() { restored.clear(); } };

    // ------------------------------------------------------------------ what the map shows

    /** Narrows {@link MapShow#LIST} to what the open list shows beyond its filter: its search and board pick. */
    interface MapNarrow { boolean lets(Casualty c, String handedTo); }
    private volatile MapNarrow mapNarrow;
    /** The card open on screen, for {@link MapShow#OPEN}; null when none is. */
    private volatile String openCard;
    /** The uids whose marker this device shows; null when it shows every card. Read on any thread. */
    private volatile java.util.Set<String> mapShown;
    private static final long MAP_RULE_DELAY_MS = 300;

    /** Set by the list while it is open; null when it closes. */
    void setMapNarrow(MapNarrow n) { mapNarrow = n; mapRuleChanged(); }

    /** The card open on screen, or null. */
    void setOpenCard(String uid) {
        if (uid == null ? openCard == null : uid.equals(openCard)) return;
        openCard = uid;
        mapRuleChanged();
    }

    /**
     * Whether this device shows the marker of {@code uid} on its map. A card the last working-out
     * did not show, e.g. one that has just arrived, is decided again on its own, so a card that
     * should show is not hidden until the next working-out.
     */
    /** Whether the last working-out of the map's choice showed {@code uid}; true when every card shows. */
    private boolean mapShownHas(String uid) {
        java.util.Set<String> s = mapShown;
        return s == null || s.contains(uid);
    }

    boolean showsOnMap(String uid) {
        java.util.Set<String> s = mapShown;
        if (s == null || s.contains(uid)) return true;
        Casualty c = store.get(uid);
        return c != null && mapLets(c, MapShow.mode(), new ListFilter.Snapshot(), mapNarrow);
    }

    /** The longest a change of what the map shows waits while changes keep coming. */
    private static final long MAP_RULE_MAX_WAIT_MS = 1000;
    /** When the oldest change not yet worked out came, or 0. */
    private volatile long mapRulePendingSince;

    /** What the map shows may have changed: worked out again shortly, once for a burst of changes. */
    void mapRuleChanged() {
        MapView mv = MapView.getMapView();
        if (mv == null || !started) return;
        long now = SystemClock.uptimeMillis();
        long since = mapRulePendingSince;
        if (since == 0) mapRulePendingSince = since = now;
        // Waits for a quiet moment, but never longer than the maximum while changes keep coming.
        if (now - since >= MAP_RULE_MAX_WAIT_MS) return;
        mv.removeCallbacks(updateMapShown);
        mv.postDelayed(updateMapShown, Math.min(MAP_RULE_DELAY_MS, since + MAP_RULE_MAX_WAIT_MS - now));
    }

    private final Runnable updateMapShown = new Runnable() {
        @Override public void run() {
            mapRulePendingSince = 0;
            if (!started || !loaded()) return;
            long begin = SystemClock.uptimeMillis();
            java.util.Set<String> was = mapShown;
            java.util.Set<String> now = mapRule();
            if (was == null && now == null) return;
            mapShown = now;
            int shown = 0, hidden = 0;
            for (MapItem mi : MapView.getMapView().getRootGroup().deepFindItems("type", CotCodec.TYPE_CASUALTY)) {
                if (!isCasualtyUid(mi.getUID())) continue;
                // Decided by the set just worked out: no card is looked at again here.
                boolean on = now == null || now.contains(mi.getUID());
                if (mi.getVisible() != on) mi.setVisible(on);
                if (on) shown++; else hidden++;
            }
            Log.i(TAG, "map shows " + (now == null ? "every card" : now.size() + " cards") + ": " + shown + " markers shown, "
                    + hidden + " hidden, in " + (SystemClock.uptimeMillis() - begin) + " ms");
            // Cards shown now whose marker was not put back while they were hidden.
            if (restoredOnce) queueRestoreMarkers();
        }
    };

    /** The uids the map shows under the current choice; null for every card. On the UI thread. */
    private java.util.Set<String> mapRule() {
        int mode = MapShow.mode();
        if (mode == MapShow.ALL) return null;
        String open = openCard;
        if (mode == MapShow.OPEN && open != null) return java.util.Collections.singleton(open);
        ListFilter.Snapshot lf = new ListFilter.Snapshot();
        MapNarrow narrow = mapNarrow;
        java.util.Set<String> out = new java.util.HashSet<>();
        for (Casualty c : store.sorted()) if (mapLets(c, MapShow.LIST, lf, narrow)) out.add(c.uid);
        return out;
    }

    /** Whether the map shows {@code c} under {@code mode}, with the list filter {@code lf} and the open list's {@code narrow}. */
    private boolean mapLets(Casualty c, int mode, ListFilter.Snapshot lf, MapNarrow narrow) {
        if (mode == MapShow.ALL) return true;
        String open = openCard;
        if (mode == MapShow.OPEN && open != null) return open.equals(c.uid);
        String to = handedTo(c.uid);
        if (!lf.shows(c, !to.isEmpty(), handedOverByMe(c.uid))) return false;
        return narrow == null || narrow.lets(c, to);
    }

    /** Debug: casualty markers on the map, shown and hidden, and how many cards the map's choice shows. On the UI thread. */
    String markerCounts() {
        int on = 0, off = 0;
        for (MapItem mi : MapView.getMapView().getRootGroup().deepFindItems("type", CotCodec.TYPE_CASUALTY)) {
            if (!isCasualtyUid(mi.getUID())) continue;
            if (mi.getVisible()) on++; else off++;
        }
        java.util.Set<String> s = mapShown;
        return on + " shown, " + off + " hidden; mode " + MapShow.mode() + ", rule " + (s == null ? "every card" : s.size() + " cards")
                + ", open " + openCard;
    }

    /** Shows or hides one marker as the map's choice says; returns whether it is shown. */
    private boolean showOrHide(MapItem item) {
        if (!isCasualtyUid(item.getUID())) return true;
        boolean on = showsOnMap(item.getUID());
        if (item.getVisible() != on) item.setVisible(on);
        return on;
    }

    /** Merge the card a casualty marker carries, if it is newer than ours. */
    private void acceptFromMarker(MapItem item) {
        if (!isCasualtyUid(item.getUID()) || !CotCodec.TYPE_CASUALTY.equals(item.getType())) return;
        try {
            CotEvent ev = CotEventFactory.createCotEvent(item);
            if (!carriesCasualty(ev)) {
                Log.d(TAG, "marker " + item.getUID() + " carries no casualty detail");
                return;
            }
            String mine = restored.get(item.getUID());
            if (mine != null) {
                if (mine.equals(ownDetail(ev))) {
                    if (BuildConfig.DEBUG) Log.d(TAG, "marker " + item.getUID() + " holds the stored card it was put back from");
                    return;
                }
                restored.remove(item.getUID());
            }
            if (oldCopyOnCard(item.getUID(), ev)) return;
            String key = markerKey(ev);
            if (key != null && key.equals(markerSeen.get(item.getUID()))) {
                if (BuildConfig.DEBUG) Log.d(TAG, "marker " + item.getUID() + " unchanged since it was last read");
                return;
            }
            receive(ev.toString());
            if (key != null) markerSeen.put(item.getUID(), key);
        } catch (Exception e) {
            Log.e(TAG, "could not read casualty " + item.getUID(), e);
        }
    }

    /**
     * True when a 0.6.1 device has just sent a casualty this device holds a card for, as found on
     * its marker; see {@link #oldCopySeen}. Its content and place are not taken in, and the marker
     * is put back where the card has it (or taken off for a withdrawn card).
     */
    private boolean oldCopyOnCard(String uid, CotEvent ev) {
        String digest = oldCopyDigest(ev);
        if (digest == null || digest.equals(oldCopySeen.get(uid))) return false;
        oldCopySeen.put(uid, digest);
        Card card;
        synchronized (this) { card = cards.get(uid); }
        // Only when the marker still holds our card: a card from another device arriving beside a
        // left-over old element is read as usual.
        Card on = card == null ? null : CardCot.fromCot(ev.toString());
        if (on == null || !on.equals(card)) return false;
        Log.i(TAG, "0.6.1 copy of " + uid + " ignored: this device holds its card");
        if (card.isVoided()) removeMarker(uid);
        else publish(CardCot.toCot(card, System.currentTimeMillis(), STALE_MS), false);
        return true;
    }

    /** A digest of the 0.6.1 casualty element of {@code ev}; null without one. */
    private static String oldCopyDigest(CotEvent ev) {
        CotDetail v1 = ev == null || ev.getDetail() == null ? null : ev.getDetail().getFirstChildByName(0, CotCodec.DETAIL_CASUALTY);
        return v1 == null ? null : Integer.toHexString(v1.toString().hashCode());
    }

    /**
     * Take in a casualty event, from the network or from our own marker.
     *
     * An event with a card is merged with ours; nothing either side holds is dropped. When the
     * result holds more than the event did, the sender is behind and the card is sent again.
     * An event without one comes from a version that replaces whole cards. For a card that merges
     * here it is taken over when that version would have it replace ours; otherwise the old rule
     * applies unchanged.
     */
    private void receive(String xml) {
        Card in = CardCot.fromCot(xml);
        if (in == null) {
            // A newer version's card: this version cannot read it, and from 0.7 it carries nothing
            // else to show. ATAK still shows its marker.
            if (CardCot.hasCard(xml)) { Log.i(TAG, "a newer version's card is not read here"); return; }
            Casualty c = CotCodec.casualtyFromCot(xml);
            if (c == null) return;
            // Sent by 0.6.1, which 0.7 does not work with: shown read-only when this device holds
            // nothing else under its uid, and never merged into a card or sent on.
            synchronized (this) {
                Card card = cards.get(c.uid);
                if (card != null) {
                    // ATAK has just put the marker back from that copy: a withdrawn card's goes again.
                    if (card.isVoided()) removeMarker(c.uid);
                    Log.i(TAG, "0.6.1 copy of " + c.uid + " ignored: this device holds its card");
                    return;
                }
                if (store.get(c.uid) != null && !receivedOld.contains(c.uid)) {
                    Log.i(TAG, "0.6.1 copy of " + c.uid + " ignored: an earlier version stored it here");
                    return;
                }
                receivedOld.add(c.uid);
            }
            accept(c, xml, CardStorage.Kind.RECEIVED_OLD);
            return;
        }
        Card merged;
        boolean news, behind, moved, other;
        synchronized (this) {
            Card mine = cards.get(in.uid);
            other = mine == null || !in.equals(mine);
            // A casualty an earlier version stored here becomes the card's base, as editing it would;
            // a read-only one (0.6.1 or newer) is replaced by the card.
            Casualty old = newer.remove(in.uid) | receivedOld.remove(in.uid) ? null : store.get(in.uid);
            Card base = mine != null ? mine : old != null ? CardBridge.fromLegacy(old) : null;
            merged = base == null ? in : Card.merge(base, in);
            // The event holds exactly our card but its marker is elsewhere: someone moved the
            // marker, here by dragging it or on a device without the plugin. Only then; an event
            // with another card is still being applied to the marker and its place means nothing.
            double[] at = mine != null && in.equals(mine) ? CardCot.point(xml) : null;
            moved = at != null && CardBridge.observeMove(merged, at[0], at[1]);
            news = mine == null || !merged.equals(mine);
            behind = !merged.equals(in);
            cards.put(in.uid, merged);
        }
        Log.d(TAG, "received " + in.uid + ": news=" + news + " behind=" + behind + " moved=" + moved);
        if (other) cancelMove(in.uid);
        // Someone else holds all we hold, e.g. another device answered first: our answer is not needed.
        if (!behind) { cancelResend(merged.uid); dropAnswer(merged.uid); }
        if (news || merged.isVoided()) arrived(merged, behind);
        else if (behind) resend(merged.uid);
    }

    /** Store and show a card that changed because of what was received. */
    private void arrived(final Card card, boolean behind) {
        Summary sum = Summary.of(card);
        persist(card.uid, CardStorage.Kind.CRDT, CardCot.toCot(card, System.currentTimeMillis(), STALE_MS), sum);
        Casualty old = store.get(card.uid);
        final Casualty c = sum.voided ? CardBridge.project(card) : sum.casualty;
        if (card.isVoided()) {
            store.remove(card.uid);
            removeMarker(card.uid);
        } else {
            store.putLocal(c);
            refreshIcon(card.uid);
        }
        if (behind) resend(card.uid);
        changed();
        final List<String> fresh = card.isVoided() ? new ArrayList<String>() : alerts.newAlerts(old == null ? null : old.latestVitals(), c.latestVitals());
        final MapView mv = MapView.getMapView();
        if (mv == null) return;
        mv.post(new Runnable() {
            @Override public void run() {
                if (!fresh.isEmpty())
                    Toast.makeText(mv.getContext(), "CASUALTY " + c.label() + ": " + fresh, Toast.LENGTH_LONG).show();
                if (onRemoteChange != null) onRemoteChange.run();
            }
        });
    }

    /**
     * Send our card again shortly, once, however many copies arrive meanwhile. Devices that hold
     * the same card find nothing new in it and stay silent, so this does not go back and forth.
     * The wait varies by device, and a copy that already holds all we hold cancels it
     * ({@link #cancelResend}), so several devices rarely answer the same sender.
     */
    private void resend(final String uid) {
        final MapView mv = MapView.getMapView();
        if (mv == null) return;
        synchronized (resends) {
            if (resends.containsKey(uid)) return;
            Runnable r = new Runnable() {
                @Override public void run() {
                    synchronized (resends) { resends.remove(uid); }
                    sendAgain(uid);
                }
            };
            resends.put(uid, r);
            mv.postDelayed(r, RESEND_DELAY_MS + jitter.nextInt(RESEND_JITTER_MS));
        }
    }

    /**
     * Send our card as it is now. Not logged as sent: only this device's own edits are sent again
     * after an outage, and a card resent then keeps the time of the edit, so it is not resent after
     * every later outage.
     */
    private void sendAgain(String uid) {
        if (!started) return;
        Card card;
        synchronized (this) { card = cards.get(uid); }
        if (card == null) return;
        String xml = CardCot.toCot(card, System.currentTimeMillis(), STALE_MS);
        if (card.isVoided()) { publishExternal(xml, true); removeMarker(uid); }
        else { publish(xml, true); refreshIcon(uid); }
    }

    /** Drop a pending {@link #resend} of this card, if any. */
    private void cancelResend(String uid) {
        Runnable r;
        synchronized (resends) { r = resends.remove(uid); }
        if (r != null) {
            MapView.getMapView().removeCallbacks(r);
            Log.d(TAG, "answer for " + uid + " not needed: a copy with everything we hold arrived");
        }
    }

    // ------------------------------------------------------------------ server link

    /**
     * Follows the TAK Server links. A link going down is noted; when one comes back, the cards
     * this device sent while it was away, or shortly before, are sent again (see {@link SendLog}).
     */
    private final class ServerLink extends CotStreamListener {
        ServerLink() { super(MapView.getMapView().getContext(), TAG, null); }

        @Override protected void connected(TAKServer server, boolean up) {
            if (up) {
                Log.i(TAG, "server link up: " + server.getConnectString());
                MapView mv = MapView.getMapView();
                mv.removeCallbacks(flush);
                mv.postDelayed(flush, FLUSH_DELAY_MS);
                scheduleDigest(FLUSH_DELAY_MS + DIGEST_AFTER_FLUSH_MS + jitter.nextInt(DIGEST_START_JITTER_MS), "link up");
            } else {
                Log.i(TAG, "server link down: " + server.getConnectString());
                sendLog.down(System.currentTimeMillis());
                saveSendLog();
            }
        }
    }

    private final Runnable flush = new Runnable() {
        @Override public void run() {
            if (!started) return;
            List<String> again = sendLog.up(System.currentTimeMillis());
            saveSendLog();
            if (again.isEmpty()) return;
            Log.i(TAG, "server link back: sending " + again.size() + " card(s) again");
            // Sent at once rather than through resend(): our own marker holds the same card, and
            // a refresh of it would cancel a pending answer.
            for (String uid : again) sendAgain(uid);
        }
    };

    // ------------------------------------------------------------------ catching up (ADR 0002)

    /** A digest goes out this long after the {@link #flush} of a link that came up, plus jitter. */
    private static final long DIGEST_AFTER_FLUSH_MS = 2000;
    private static final int DIGEST_START_JITTER_MS = 5000;
    /** The catch-up setting: 5, 15 (the default) or 60 minutes between digests while a link is up, or off. */
    static String catchUp() { return prefs().getString(io.github.vipersq.casualtykit.core.SettingsFile.CATCH_UP, Digest.EVERY_DEFAULT); }

    /** Set from the plugin's settings screen; the listener below plans the next digest. */
    static void setCatchUp(String v) { prefs().edit().putString(io.github.vipersq.casualtykit.core.SettingsFile.CATCH_UP, v).apply(); }

    private static android.content.SharedPreferences prefs() {
        return android.preference.PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    /** The setting may also change from ATAK's preference screen or an imported settings file. Held here: preferences keep listeners weakly. */
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener catchUpListener = (sp, key) -> {
        if (io.github.vipersq.casualtykit.core.SettingsFile.CATCH_UP.equals(key)) catchUpChanged();
    };

    /** The next timed digest, from the setting, give or take an eighth of it; -1 when timed digests are off. */
    private long nextTimedDigest() {
        long every = Digest.everyMs(catchUp());
        if (every <= 0) return -1;
        int spread = (int) (every / 4);
        return every - spread / 2 + jitter.nextInt(spread);
    }

    /** After the setting changed: plan the next timed digest from now, or drop it when off. */
    void catchUpChanged() {
        // A digest for a start or a link that came up stays planned; the timer follows it.
        if (!started || !"timer".equals(nextDigestWhy)) return;
        long next = nextTimedDigest();
        if (next < 0) MapView.getMapView().removeCallbacks(digestTimer);
        else scheduleDigest(next, "timer");
        Log.d(TAG, "catch-up every " + catchUp() + (next < 0 ? "" : ", next in " + next / 1000 + " s"));
    }
    /** A digest is stale after this; it is never kept on the map. */
    private static final long DIGEST_STALE_MS = 60_000L;
    /** Answers to a digest start after up to this, so that another device may answer first. */
    private static final int ANSWER_JITTER_MS = 3000;
    /** At most 4 answers a second: 5 cards a second arrived intact in the large-data runs, 15 did not. */
    private static final long ANSWER_PACE_MS = 250;
    /** Cards to send again for a digest, in order; see {@link #answerPacer}. */
    private final java.util.LinkedHashSet<String> answers = new java.util.LinkedHashSet<>();
    private boolean pacing;
    private String nextDigestWhy = "timer";

    /** Send the next digest after {@code delay}; any digest already planned is replaced. */
    private void scheduleDigest(long delay, String why) {
        MapView mv = MapView.getMapView();
        mv.removeCallbacks(digestTimer);
        nextDigestWhy = why;
        mv.postDelayed(digestTimer, delay);
    }

    private final Runnable digestTimer = new Runnable() {
        @Override public void run() {
            if (!started) return;
            sendDigest(nextDigestWhy);
            nextDigestWhy = "timer";
            long next = nextTimedDigest();
            if (next >= 0) scheduleDigest(next, "timer");
        }
    };

    /** Whether a TAK Server link is up. */
    boolean linkUp() {
        ServerLink l = link;
        return started && l != null && l.isConnected();
    }

    /**
     * Send a digest of the cards held here, so that devices find what this one missed and send it
     * (ADR 0002). Not sent without a server link. Returns whether it was sent.
     */
    boolean sendDigest(String why) {
        if (!linkUp()) { Log.d(TAG, "no digest (" + why + "): no server link"); return false; }
        Map<String, Integer> states = states();
        Digest d = Digest.of(states, Digest.bucketsFor(states.size()));
        boolean sent = publishExternal(d.toCot(MapView.getDeviceUid(), System.currentTimeMillis(), DIGEST_STALE_MS), true);
        Log.i(TAG, "digest sent (" + why + "): " + states.size() + " cards in " + d.n + " buckets");
        return sent;
    }

    /** Debug: the size of a digest made now, and the time it takes. */
    String digestStats() {
        long t = System.nanoTime();
        Map<String, Integer> states = states();
        Digest d = Digest.of(states, Digest.bucketsFor(states.size()));
        int size = d.toCot(MapView.getDeviceUid(), System.currentTimeMillis(), DIGEST_STALE_MS).length();
        return states.size() + " cards in " + d.n + " buckets, " + size + " characters, " + (System.nanoTime() - t) / 1000 + " us";
    }

    /** {@link Digest#state} of every card that merges, by uid, from the summaries. */
    private Map<String, Integer> states() {
        Map<String, Integer> out = new HashMap<>();
        for (Map.Entry<String, Summary> e : summaries.entrySet()) if (e.getValue().merges) out.put(e.getKey(), e.getValue().state);
        return out;
    }

    private void onDigest(CotEvent ev) {
        if (Digest.uidFor(MapView.getDeviceUid()).equals(ev.getUID())) return;
        final String xml = ev.toString();
        final String from = ev.getUID();
        Runnable r = new Runnable() { @Override public void run() { answer(from, Digest.fromCot(xml)); } };
        if (whenLoaded(r)) return;
        r.run();
    }

    /** Queue our cards in the buckets where the received digest differs from ours. */
    private void answer(String from, Digest theirs) {
        if (theirs == null || !started) return;
        Map<String, Integer> states = states();
        List<Integer> differ = Digest.of(states, theirs.n).differing(theirs);
        if (differ.isEmpty()) { Log.d(TAG, "digest from " + from + ": same cards"); return; }
        java.util.Set<Integer> buckets = new java.util.HashSet<>(differ);
        int queued = 0;
        synchronized (answers) {
            for (String uid : states.keySet()) if (buckets.contains(Digest.bucket(uid, theirs.n)) && answers.add(uid)) queued++;
        }
        Log.i(TAG, "digest from " + from + ": " + differ.size() + " of " + theirs.n + " buckets differ, " + queued + " card(s) to send");
        startPacer(ANSWER_JITTER_MS == 0 ? 0 : jitter.nextInt(ANSWER_JITTER_MS));
    }

    private void startPacer(long delay) {
        synchronized (answers) {
            if (pacing || answers.isEmpty()) return;
            pacing = true;
        }
        postToMap(answerPacer, delay);
    }

    /** Sends the queued answers one at a time, {@link #ANSWER_PACE_MS} apart. */
    private final Runnable answerPacer = new Runnable() {
        @Override public void run() {
            String uid = null;
            synchronized (answers) {
                java.util.Iterator<String> it = answers.iterator();
                if (it.hasNext()) { uid = it.next(); it.remove(); }
                if (uid == null || !started) { pacing = false; return; }
            }
            sendAgain(uid);
            MapView.getMapView().postDelayed(this, ANSWER_PACE_MS);
        }
    };

    /** Drop a queued answer: a copy holding all we hold of this card has arrived. */
    private void dropAnswer(String uid) {
        synchronized (answers) {
            if (answers.remove(uid)) Log.d(TAG, "answer for " + uid + " not needed: a copy with everything we hold arrived");
        }
    }

    private final Runnable flushIfConnected = new Runnable() {
        @Override public void run() {
            ServerLink l = link;
            if (started && l != null && l.isConnected()) flush.run();
        }
    };

    private void logSent(String uid) {
        sendLog.sent(uid, System.currentTimeMillis());
        saveSendLog();
    }

    /**
     * Read the log kept by the last run. A run that ended with the link up may have sent into a
     * dead link just before, so it counts as an outage from now: when the link is seen up, the
     * cards sent in the last {@link SendLog#GRACE_MS} are sent again.
     */
    private void loadSendLog() {
        File f = new File(dir, SEND_LOG);
        try {
            SqliteCardStorage db = storage;
            String text = db != null ? db.meta(Migration.SEND_LOG) : IOProviderFactory.exists(f) ? read(f) : null;
            sendLog = text != null ? SendLog.read(text) : new SendLog();
        } catch (Exception e) {
            Log.e(TAG, "could not read the send log", e);
            sendLog = new SendLog();
        }
        sendLog.down(System.currentTimeMillis());
        saveSendLog();
    }

    private void saveSendLog() {
        SqliteCardStorage db = storage;
        if (db == null) { if (dir != null) write(new File(dir, SEND_LOG), sendLog.write()); return; }
        try {
            db.setMeta(Migration.SEND_LOG, sendLog.write());
        } catch (Exception e) {
            Log.e(TAG, "could not save the send log", e);
        }
    }

    /**
     * A casualty that is not a card (a 0.6.1 device's), stored as {@code event} came under
     * {@code kind} if it supersedes what this device holds, and shown.
     */
    private void accept(final Casualty c, String event, CardStorage.Kind kind) {
        try {
            if (c == null) return;
            Casualty old = store.get(c.uid);
            Vitals before = old == null ? null : old.latestVitals();
            if (!store.mergeRemote(c)) return;
            persist(c.uid, kind, event, Summary.of(c));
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
