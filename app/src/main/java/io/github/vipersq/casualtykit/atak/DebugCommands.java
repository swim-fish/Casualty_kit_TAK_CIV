package io.github.vipersq.casualtykit.atak;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

import com.atakmap.android.maps.MapView;
import com.atakmap.coremap.log.Log;

import java.util.HashMap;
import java.util.Map;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.NineLine;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Vitals;
import io.github.vipersq.casualtykit.core.crdt.Card;

/**
 * Debug builds only: edit cards from adb, to test syncing without tapping through the screens.
 *
 * <pre>
 * adb shell am broadcast -a io.github.vipersq.casualtykit.DEBUG --es op new --es uid CASKIT-T1 --es name LIN
 * adb shell am broadcast -a io.github.vipersq.casualtykit.DEBUG --es op open --es uid CASKIT-T1
 * adb shell am broadcast -a io.github.vipersq.casualtykit.DEBUG --es op save --es uid CASKIT-T1 --es blood O+ --ei pulse 118
 * adb shell am broadcast -a io.github.vipersq.casualtykit.DEBUG --es op withdraw --es uid CASKIT-T1
 * adb shell am broadcast -a io.github.vipersq.casualtykit.DEBUG --es op dd1380 --es uid CASKIT-T1 --es fmt pdf|png|jpeg --es page letter|a4 [--es lang en|zh-TW] [--es last4 1234]
 * </pre>
 *
 * {@code forget} removes a card from this device only, as Remove data does, to clean up after a test;
 * {@code forgetprefix} does so for every card whose uid starts with {@code uid} (8 characters or more).
 * {@code dump} logs every stored card with the SHA-256 of its event; {@code verify} makes every
 * stored summary again from its event and logs how many differ; {@code dropsummaries} removes every
 * stored summary so the next start makes them again.
 * {@code drafts} logs the edits not saved yet. {@code showpane} opens the pane as the marker's
 * radial menu does, on the card of {@code uid} or on the list; {@code new} and {@code save} with
 * {@code --ez send false} keep the card on this device.
 * {@code open} holds the card as a screen would; a later {@code save} for the same uid then saves
 * from that held copy, as a screen that stayed open while updates arrived. Without a held copy
 * {@code save} opens and saves at once. Fields: name, blood, sex, allergies, unit, notes, status,
 * precedence, pulse.
 */
final class DebugCommands extends BroadcastReceiver {
    static final String ACTION = "io.github.vipersq.casualtykit.DEBUG";
    private static final String TAG = "CasualtyKitDebug";
    /** The only 9-line uids the request ops make or remove. */
    private static final String TEST_REQUEST = "CASKIT-9L-TEST-";
    private final Repo repo;
    private final Map<String, Casualty> heldCopy = new HashMap<>();
    private final Map<String, Card> heldSeen = new HashMap<>();

    /** Further debug ops kept in {@code app/build-types/debug}, so that no other build has them. */
    interface Extra {
        void register();
        void unregister();
        /** Handles the op, or returns false when it is not one of its own. */
        boolean handle(String op, Intent i) throws Exception;
    }

    /** Null where the build has no extra ops. */
    private final Extra extra;

    DebugCommands(Repo repo) { this.repo = repo; this.extra = loadExtra(repo); }

    /** Found by name: this source set also builds without the class. */
    private static Extra loadExtra(Repo repo) {
        try {
            return (Extra) Class.forName(DebugCommands.class.getPackage().getName() + ".AttachmentProbe")
                    .getDeclaredConstructor(Repo.class).newInstance(repo);
        } catch (Exception e) {
            Log.i(TAG, "no extra debug ops");
            return null;
        }
    }

    /**
     * Only a sender holding this permission is heard. adb's shell holds it; ordinary apps cannot get
     * it, so another app on the device cannot remove or convert cards through these commands.
     */
    private static final String SENDER_PERMISSION = "android.permission.DUMP";

    // Before Android 13 there is no flag to give; from 13 on the receiver is exported so adb reaches it.
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    void register() {
        Context ctx = MapView.getMapView().getContext();
        IntentFilter f = new IntentFilter(ACTION);
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(this, f, SENDER_PERMISSION, null, Context.RECEIVER_EXPORTED);
        else ctx.registerReceiver(this, f, SENDER_PERMISSION, null);
        if (extra != null) extra.register();
    }

    void unregister() {
        heldCopy.clear();
        heldSeen.clear();
        if (extra != null) extra.unregister();
        try { MapView.getMapView().getContext().unregisterReceiver(this); } catch (Exception ignored) { }
    }

    @Override public void onReceive(Context context, Intent i) {
        try {
            String op = i.getStringExtra("op"), uid = i.getStringExtra("uid");
            if (op != null && extra != null && extra.handle(op, i)) return;
            // "uid" here is a prefix: only casualties whose uid starts with it are converted.
            if ("convert".equals(op)) { Log.i(TAG, "old format before=" + repo.oldFormatCount() + " converted=" + repo.convertOldFormat(uid == null ? "" : uid)); return; }
            // The stored events: one line per card with the SHA-256 of its event, then a count.
            // dump and verify read every stored event: off the UI thread, so thousands do not freeze ATAK.
            if ("dump".equals(op)) {
                new Thread(() -> {
                    try {
                        java.util.List<String> rows = repo.storedHashes();
                        for (String r : rows) Log.i(TAG, "stored " + r);
                        Log.i(TAG, "stored cards: " + rows.size() + ", database=" + repo.usesDatabase() + ", listed=" + repo.store.size());
                    } catch (Exception e) { Log.e(TAG, "dump failed", e); }
                }, "casualtykit-dump").start();
                return;
            }
            if ("showpane".equals(op)) {
                com.atakmap.android.ipc.AtakBroadcast.getInstance().sendBroadcast(
                        new Intent(CasualtyMenu.OPEN).putExtra("uid", uid == null ? "" : uid));
                return;
            }
            if ("mapshow".equals(op)) {
                MapShow.setMode(Integer.parseInt(i.getStringExtra("mode")));
                repo.mapRuleChanged();
                Log.i(TAG, "map shows mode " + MapShow.mode());
                return;
            }
            // Edits not saved yet: which cards, and the text fields as they would come back.
            if ("drafts".equals(op)) {
                java.util.List<io.github.vipersq.casualtykit.core.store.Draft> all = repo.drafts();
                Log.i(TAG, "drafts: " + all.size() + ", stored=" + repo.draftsStored());
                for (io.github.vipersq.casualtykit.core.store.Draft d : all) {
                    Casualty f = d.shown();
                    Log.i(TAG, "draft " + d.uid + " new=" + d.isNew + " name=" + f.name + " unit=" + f.unit + " notes=" + f.notes.replace('\n', '/')
                            + " " + f.precedence + " vitals=" + f.vitals.size() + " injuries=" + f.injuries.size() + " picks=" + d.picks);
                }
                return;
            }
            if ("markers".equals(op)) { Log.i(TAG, "markers: " + repo.markerCounts()); return; }
            // A 9-line request on this map only (not sent), titled and uid'd with a test prefix;
            // "stock" true leaves out the CasualtyKit detail; "card" links a casualty card.
            if ("request".equals(op) && uid != null && uid.startsWith(TEST_REQUEST)) {
                NineLine n = new NineLine();
                n.uid = uid;
                n.title = i.getStringExtra("title") == null ? "TEST-9L" : i.getStringExtra("title");
                double[] here = repo.here(false);
                n.lat = here[0]; n.lon = here[1];
                n.locationText = repo.mgrs(n.lat, n.lon);
                n.precedence[Tccc.Precedence.URGENT.ordinal()] = 1;
                n.litter = 1;
                // "full" true fills every line, to check how each one shows.
                if (i.getBooleanExtra("full", false)) {
                    n.freq = "38.90"; n.callsign = "DUSTOFF 21";
                    n.precedence[Tccc.Precedence.PRIORITY.ordinal()] = 1;
                    n.ambulatory = 1;
                    n.hoist = true; n.ventilator = true;
                    n.security = Tccc.Security.POSSIBLE_ENEMY; n.marking = Tccc.Marking.SMOKE;
                    n.nationality[Tccc.Nationality.NONUS_MILITARY.ordinal()] = 1;
                    n.nationality[Tccc.Nationality.NONUS_CIVILIAN.ordinal()] = 1;
                    n.terrainRough = true;
                }
                // "all" true sets every value each line can hold, to check how ATAK's Brief reads them.
                if (i.getBooleanExtra("all", false)) {
                    n.freq = "38.90"; n.callsign = "DUSTOFF 21";
                    for (Tccc.Precedence p : Tccc.Precedence.values()) n.precedence[p.ordinal()] = p.ordinal() + 1;
                    n.hoist = true; n.extraction = true; n.ventilator = true; n.equipmentOther = "Blood";
                    n.litter = 2; n.ambulatory = 3;
                    n.marking = Tccc.Marking.OTHER; n.markingOther = "VS-17 orange";
                    for (Tccc.Nationality x : Tccc.Nationality.values()) n.nationality[x.ordinal()] = x.ordinal() + 1;
                    n.nbc = "C"; n.terrainSlope = true; n.terrainSlopeDir = "SE"; n.terrainRough = true; n.terrainLoose = true;
                    n.terrainOther = "Power lines"; n.remarks = "TEST remarks";
                }
                if (i.hasExtra("litter")) n.litter = i.getIntExtra("litter", 0);
                if (i.hasExtra("ambulatory")) n.ambulatory = i.getIntExtra("ambulatory", 0);
                if (i.hasExtra("security")) n.security = Tccc.Security.valueOf(i.getStringExtra("security"));
                if (i.hasExtra("marking")) n.marking = Tccc.Marking.valueOf(i.getStringExtra("marking"));
                String card = i.getStringExtra("card");
                if (card != null) n.casualtyUids.add(card);
                n.updated = System.currentTimeMillis();
                Log.i(TAG, "request " + uid + " put here: " + repo.putRequestHere(n, i.getBooleanExtra("stock", false)));
                return;
            }
            // The CoT ATAK makes from a marker when it shares it, and its menu meta, to check the menu stays local.
            if ("markercot".equals(op) && uid != null) {
                com.atakmap.android.maps.MapItem mi = MapView.getMapView().getRootGroup().deepFindUID(uid);
                if (mi == null) { Log.i(TAG, "markercot " + uid + ": not on the map"); return; }
                com.atakmap.coremap.cot.event.CotEvent ev = com.atakmap.android.importexport.CotEventFactory.createCotEvent(mi);
                String cot = ev == null ? "" : ev.toString();
                Log.i(TAG, "markercot " + uid + ": menu meta " + (mi.hasMetaValue("menu") ? mi.getMetaString("menu", "").length() + " chars" : "none")
                        + "; cot " + cot.length() + " chars, has menu=" + cot.contains("<menu") + ", has base64=" + cot.contains("base64://"));
                return;
            }
            if ("forgetrequest".equals(op) && uid != null && uid.startsWith(TEST_REQUEST)) {
                com.atakmap.android.maps.MapItem mi = MapView.getMapView().getRootGroup().deepFindUID(uid);
                Log.i(TAG, "request " + uid + " removed: " + (mi != null && mi.removeFromGroup()));
                return;
            }
            if ("dropsummaries".equals(op)) { repo.dropSummaries(); Log.i(TAG, "dropped every stored summary"); return; }
            // Every stored summary made again from its event and compared: a difference is a bug.
            if ("verify".equals(op)) {
                new Thread(() -> {
                    try {
                        long t = android.os.SystemClock.uptimeMillis();
                        java.util.List<String> bad = repo.verifySummaries();
                        for (int k = 0; k < Math.min(20, bad.size()); k++) Log.w(TAG, "summary differs: " + bad.get(k));
                        Log.i(TAG, "verified summaries: " + bad.size() + " differ, in " + (android.os.SystemClock.uptimeMillis() - t) + " ms; cache " + repo.cacheStats());
                    } catch (Exception e) { Log.e(TAG, "verify failed", e); }
                }, "casualtykit-verify").start();
                return;
            }
            // Send a digest now (ADR 0002), as the Settings button does.
            if ("digest".equals(op)) { Log.i(TAG, "digest asked: " + (repo.sendDigest("debug") ? "sent" : "not sent")); return; }
            // "uid" here is a prefix: every casualty whose uid starts with it is removed from this device.
            if ("forgetprefix".equals(op) && uid != null && uid.length() >= 8) {
                long t = android.os.SystemClock.uptimeMillis();
                int n = repo.deletePrefix(uid);
                Log.i(TAG, "removed from this device " + n + " cards starting " + uid + " in " + (android.os.SystemClock.uptimeMillis() - t) + " ms");
                return;
            }
            // DD1380 batch plan step B0: many cards into one PDF or one ZIP of images, with time and
            // memory. "uid" is a prefix; "n" how many cards; "part" cards per file (0: one file);
            // "keep" false deletes each file once measured. Written as DD1380-B0-*.
            if ("dd1380measure".equals(op) && uid != null && uid.length() >= 8) {
                final java.util.List<Casualty> cards = new java.util.ArrayList<>();
                int want = i.getIntExtra("n", 50);
                for (Casualty x : repo.store.sorted()) if (x.uid != null && x.uid.startsWith(uid) && cards.size() < want) cards.add(x);
                final String fmt = i.getStringExtra("fmt"), page = i.getStringExtra("page");
                final String lang = i.hasExtra("lang") ? i.getStringExtra("lang") : Dd1380Export.lang();
                final boolean plain = i.getBooleanExtra("plain", true), keep = i.getBooleanExtra("keep", true);
                final int part = i.getIntExtra("part", 0);
                new Thread(() -> {
                    Dd1380Export.hold();
                    try { Dd1380Measure.run(cards, fmt, "a4".equals(page), lang, plain, part, keep); }
                    catch (Throwable e) { Log.e(TAG, "dd1380measure failed", e); }
                    finally { Dd1380Export.release(); }
                }, "casualtykit-dd1380-b0").start();
                return;
            }
            if (op == null || uid == null) { Log.w(TAG, "need op and uid"); return; }
            if (op.equals("withdraw")) { repo.withdraw(uid); Log.i(TAG, "withdrew " + uid); return; }
            if (op.equals("forget")) { repo.delete(uid); Log.i(TAG, "removed from this device " + uid); return; }
            if (op.equals("requested")) { repo.markRequested(uid); Log.i(TAG, "marked requested " + uid); return; }
            if (op.equals("released")) { repo.markReleased(uid); Log.i(TAG, "marked released " + uid); return; }
            // DD1380 files of a card into atak/export/dd1380/, off the UI thread, with the time it took.
            if (op.equals("dd1380")) {
                final Casualty stored = repo.store.get(uid);
                if (stored == null) { Log.w(TAG, "no card " + uid); return; }
                final String fmt = i.getStringExtra("fmt"), page = i.getStringExtra("page"), last4 = i.getStringExtra("last4");
                final String lang = i.hasExtra("lang") ? i.getStringExtra("lang") : Dd1380Export.lang();
                final boolean newer = repo.isNewer(uid);
                new Thread(() -> {
                    try {
                        long t0 = android.os.SystemClock.uptimeMillis();
                        Dd1380Export.Format f = "png".equals(fmt) ? Dd1380Export.Format.PNG : "jpeg".equals(fmt) || "jpg".equals(fmt) ? Dd1380Export.Format.JPEG : Dd1380Export.Format.PDF;
                        boolean a4 = page == null ? Dd1380Export.a4() : "a4".equals(page);
                        java.util.List<java.io.File> files = Dd1380Export.write(Dd1380Export.plugin, stored,
                                Dd1380Export.form(stored, last4, newer, lang), f, a4, Dd1380Export.folder());
                        long ms = android.os.SystemClock.uptimeMillis() - t0;
                        for (java.io.File x : files) Log.i(TAG, "dd1380 wrote " + x + " (" + x.length() + " bytes)");
                        Log.i(TAG, "dd1380 " + uid + " " + f + (a4 ? " A4" : " Letter") + " " + lang + ": " + files.size() + " file(s) in " + ms + " ms");
                    } catch (Exception e) { Log.e(TAG, "dd1380 failed", e); }
                }, "casualtykit-dd1380").start();
                return;
            }
            if (op.equals("handover")) {
                String at = i.getStringExtra("at");
                boolean ok = repo.handOver(uid, i.getStringExtra("to"), at == null ? "" : at, i.getStringExtra("touid"), repo.snapshot(uid));
                Log.i(TAG, "handed over " + uid + " sent=" + ok);
                return;
            }
            if (op.equals("open")) {
                Casualty stored = repo.store.get(uid);
                if (stored == null) { Log.w(TAG, "no card " + uid); return; }
                heldCopy.put(uid, copy(stored));
                heldSeen.put(uid, repo.snapshot(uid));
                Log.i(TAG, "holding " + uid);
                return;
            }
            Casualty c; Card seen;
            if (op.equals("new")) {
                c = new Casualty();
                c.uid = uid; c.rev = 0;
                double[] p = repo.here(false);
                c.lat = i.getDoubleExtra("lat", p[0]); c.lon = i.getDoubleExtra("lon", p[1]);
                c.timeOfInjury = System.currentTimeMillis();
                c.firstResponder = repo.callsign();
                seen = new Card(uid);
            } else if (op.equals("save")) {
                c = heldCopy.remove(uid);
                seen = heldSeen.remove(uid);
                if (c == null) {
                    Casualty stored = repo.store.get(uid);
                    if (stored == null) { Log.w(TAG, "no card " + uid); return; }
                    c = copy(stored);
                    seen = repo.snapshot(uid);
                }
            } else { Log.w(TAG, "unknown op " + op); return; }
            if (i.hasExtra("name")) c.name = i.getStringExtra("name");
            if (i.hasExtra("blood")) c.bloodType = i.getStringExtra("blood");
            if (i.hasExtra("sex")) c.sex = Casualty.sexOf(i.getStringExtra("sex"));
            if (i.hasExtra("allergies")) c.allergies = i.getStringExtra("allergies");
            if (i.hasExtra("unit")) c.unit = i.getStringExtra("unit");
            if (i.hasExtra("notes")) c.notes = i.getStringExtra("notes");
            if (i.hasExtra("status")) c.status = Tccc.Status.valueOf(i.getStringExtra("status"));
            if (i.hasExtra("precedence")) c.precedence = Tccc.Precedence.valueOf(i.getStringExtra("precedence"));
            if (i.hasExtra("pulse")) c.vitals.add(new Vitals(System.currentTimeMillis()).pulse(i.getIntExtra("pulse", 0)));
            boolean send = i.getBooleanExtra("send", true), ok = repo.save(c, seen, send);
            Log.i(TAG, op + " " + uid + " sent=" + (ok && send) + " conflicts=" + repo.conflicts(uid));
        } catch (Exception e) {
            Log.e(TAG, "debug command failed", e);
        }
    }

    private static Casualty copy(Casualty c) {
        return CotCodec.casualtyFromCot(CotCodec.toCot(c, System.currentTimeMillis(), Repo.STALE_MS));
    }
}
