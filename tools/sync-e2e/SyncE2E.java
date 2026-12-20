import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Vitals;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;
import io.github.vipersq.casualtykit.core.crdt.CardCot;
import io.github.vipersq.casualtykit.core.crdt.Entry;

/**
 * End-to-end sync test through a TAK Server: an emulator running the debug plugin on one side, this
 * program as a second device on the other. This side uses the plugin's own merge core, connects to
 * the server with the client certificate of an ATAK data package, and drives the emulator with the
 * plugin's debug broadcasts over adb.
 *
 *   java -cp <core classes>;. SyncE2E <data package .dpk> <host> <port> <adb serial> <out dir>
 *
 * Each scenario uses a card of its own and ends by comparing the card the emulator stored with the
 * card this side holds. Results go to <out dir>/results.txt, every event seen to events.log.
 */
public class SyncE2E {
    static final String DIR = "/sdcard/atak/tools/casualtykit/";
    static final String ME = "probeB", ME_CS = "PROBE-B";
    static final long STALE = 86_400_000L;
    static SSLSocket sock;
    static OutputStream out;
    static String adb;
    static PrintWriter results, events;
    static final Map<String, Card> replica = new HashMap<>();          // what this side has merged, by uid
    static final Map<String, List<String>> received = new HashMap<>(); // every event received, by uid
    static final List<String> uids = new ArrayList<>();
    /** Set -De2e.run to go on with the cards of an earlier run, as afterUpgradeFromOlder does. */
    static final String run = System.getProperty("e2e.run", Long.toString(System.currentTimeMillis() % 1_000_000, 36).toUpperCase());
    static File outDir;
    static int passed, failed;

    public static void main(String[] a) throws Exception {
        File dir = new File(a[4]);
        dir.mkdirs();
        outDir = dir;
        adb = a[3];
        results = new PrintWriter(new File(dir, "results.txt"), "UTF-8");
        events = new PrintWriter(new File(dir, "events.log"), "UTF-8");
        connect(a[0], a[1], Integer.parseInt(a[2]));
        say("run " + run + " connected to " + a[1] + ":" + a[2] + " as second sender (TLS client, data package certificate)");
        String only = a.length > 5 ? a[5] : "";
        // The earlier version on the emulator takes no debug commands, so it cannot warm up.
        if (!only.equals("toRealOlderVersion") && !warmUp()) {
            check("warm-up: the server forwards the emulator's cards to this side within 90 s", false, "");
            say("uids of this run: " + uids);
            say("RESULT passed=" + passed + " failed=" + failed);
            results.close(); events.close();
            sock.close();
            System.exit(1);
        }
        String[] names = { "create", "concurrentRecords", "concurrentField", "editWhileOpen", "offlineThenReconnect",
                "nineLineAgainstPerson", "withdraw", "olderVersion", "staleCopyReplayed", "wrongClock", "markerMoved", "quietAfterConvergence", "handover", "convertOnDevice", "conflictLeftForTheScreen", "toRealOlderVersion", "afterUpgradeFromOlder" };
        java.util.Set<String> askedOnly = new java.util.HashSet<>(java.util.Arrays.asList("conflictLeftForTheScreen", "toRealOlderVersion", "afterUpgradeFromOlder"));
        for (String n : names) {
            if (!only.isEmpty() && !only.contains(n)) continue;
            if (only.isEmpty() && askedOnly.contains(n)) continue;   // only when asked for
            try {
                SyncE2E.class.getDeclaredMethod(n).invoke(null);
            } catch (java.lang.reflect.InvocationTargetException e) {
                check(n + ": no exception", false, String.valueOf(e.getCause()));
            }
        }
        say("uids of this run: " + uids);
        say("RESULT passed=" + passed + " failed=" + failed);
        results.close(); events.close();
        sock.close();
        System.exit(failed == 0 ? 0 : 1);
    }

    /**
     * The TLS handshake finishing does not mean the server forwards to this connection yet: right after
     * ATAK connects, TAK Server can take more than 5 s to add the subscription, and a card sent in that
     * gap is never forwarded here (the server does not replay it). The plugin itself can also load
     * 20 s or more after ATAK connects, and a broadcast sent before that is dropped. So before the
     * first scenario, have the emulator send a card of its own and wait until it arrives, resending
     * every 10 s for up to 90 s: "new" while the emulator has not stored the card, "save" once it has.
     * The card is then removed from the emulator; its server row goes with the run's other uids.
     */
    static boolean warmUp() throws Exception {
        String uid = uid("WARM");
        long start = now();
        boolean ok = false;
        for (int i = 0; i < 9 && !ok; i++) {
            if (emuFile(uid) == null) emu("new", uid, "--es", "name", "WARM", "--ei", "pulse", "90");
            else emu("save", uid, "--ei", "pulse", Integer.toString(90 + i));
            ok = waitFor(10, () -> replica.containsKey(uid));
        }
        emu("forget", uid);
        say("warm-up " + (ok ? "reached this side after " + (now() - start) / 1000 + " s" : "never reached this side"));
        return ok;
    }

    // ------------------------------------------------------------- scenarios

    static void create() throws Exception {
        String uid = uid("S01");
        emu("new", uid, "--es", "name", "LIN", "--es", "blood", "O+", "--ei", "pulse", "118");
        check("S01 card created on the emulator reaches the second sender", waitFor(15, () -> replica.containsKey(uid)), "");
        Casualty c = CardBridge.project(replica.get(uid));
        check("S01 fields and vitals arrive", c.name.equals("LIN") && c.bloodType.equals("O+") && c.vitals.size() == 1, c.name + " " + c.bloodType + " vitals=" + c.vitals.size());
        check("S01 event still reads as an old-format casualty", legacyOf(uid) != null && legacyOf(uid).name.equals("LIN"), "");
        converged("S01", uid);
    }

    static void concurrentRecords() throws Exception {
        String uid = uid("S02");
        Card base = seed(uid);
        // Both add vitals from the same card, neither having seen the other's.
        Card mine = base.copy();
        mine.add(ME, now(), Entry.VITALS, Card.attrs("pulse", "101"));
        mine.add(ME, now() + 1000, Entry.VITALS, Card.attrs("pulse", "102"));
        emu("save", uid, "--ei", "pulse", "131");
        emu("save", uid, "--ei", "pulse", "132");
        send(mine);
        check("S02 both devices hold all five vitals (one from the start, two added on each side)", waitFor(20, () -> vitals(emuCard(uid)) == 5 && vitals(replica.get(uid)) == 5),
                "emulator=" + vitals(emuCard(uid)) + " second=" + vitals(replica.get(uid)));
        converged("S02", uid);
    }

    static void concurrentField() throws Exception {
        String uid = uid("S03");
        Card base = seed(uid);
        Card mine = base.copy();
        mine.set(ME, now(), CardBridge.BLOOD, "A+");
        emu("save", uid, "--es", "blood", "B+");
        send(mine);
        check("S03 both blood types are kept on the emulator", waitFor(20, () -> emuCard(uid) != null && emuCard(uid).fieldValues(CardBridge.BLOOD).size() == 2),
                String.valueOf(emuCard(uid) == null ? null : emuCard(uid).fieldValues(CardBridge.BLOOD)));
        converged("S03", uid);
        check("S03 both sides show the same one meanwhile", CardBridge.project(emuCard(uid)).bloodType.equals(CardBridge.project(replica.get(uid)).bloodType), "");
        emu("save", uid);   // a save from a screen that shows the conflict settles it
        check("S03 a save on the emulator settles it everywhere", waitFor(20, () -> replica.get(uid).fieldValues(CardBridge.BLOOD).size() == 1
                && emuCard(uid).fieldValues(CardBridge.BLOOD).size() == 1), String.valueOf(replica.get(uid).fieldValues(CardBridge.BLOOD)));
        converged("S03 after settling", uid);
    }

    static void editWhileOpen() throws Exception {
        String uid = uid("S04");
        seed(uid);
        emu("open", uid);
        Card mine = replica.get(uid).copy();
        mine.add(ME, now(), Entry.TX, Card.attrs("group", "C", "code", "TXA", "detail", "1 g IV"));
        mine.set(ME, now(), CardBridge.UNIT, "2-BN");
        send(mine);
        check("S04 update arrives while the emulator's screen is open", waitFor(20, () -> emuCard(uid) != null && emuCard(uid).live(Entry.TX).size() == 1), "");
        emu("save", uid, "--es", "allergies", "penicillin", "--ei", "pulse", "140");
        check("S04 the save keeps the update and adds its own", waitFor(20, () -> {
            Casualty c = CardBridge.project(emuCard(uid));
            return c.treatments.size() == 1 && c.unit.equals("2-BN") && c.allergies.equals("penicillin") && c.vitals.size() == 2;
        }), describe(emuCard(uid)));
        check("S04 nothing is left to confirm", emuCard(uid).conflictingFields().isEmpty(), String.valueOf(emuCard(uid).conflictingFields()));
        converged("S04", uid);
    }

    static void offlineThenReconnect() throws Exception {
        String uid = uid("S05");
        Card away = seed(uid);
        // The second sender goes out of contact: it edits three times and sends nothing, and takes
        // in nothing of what the emulator does meanwhile. (Cutting the emulator off instead does
        // not work here: removing the adb reverse leaves its open connection up.)
        for (int i = 0; i < 3; i++) away.add(ME, now() + i, Entry.VITALS, Card.attrs("pulse", String.valueOf(160 + i)));
        emu("save", uid, "--es", "notes", "note-while-away", "--ei", "pulse", "150");
        emu("save", uid, "--es", "unit", "3-BN");
        check("S05 the emulator went on editing alone", waitFor(10, () -> vitals(emuCard(uid)) == 2 && CardBridge.project(emuCard(uid)).unit.equals("3-BN")), describe(emuCard(uid)));
        // Back in contact, it sends the card as it has it, missing both of the emulator's edits.
        send(away);
        check("S05 after it is back both hold all five vitals", waitFor(20, () -> vitals(emuCard(uid)) == 5 && vitals(replica.get(uid)) == 5),
                "emulator=" + vitals(emuCard(uid)) + " second=" + vitals(replica.get(uid)));
        Casualty c = CardBridge.project(emuCard(uid));
        check("S05 the emulator's edits survive the older card", c.notes.equals("note-while-away") && c.unit.equals("3-BN"), c.notes + " " + c.unit);
        converged("S05", uid);
    }

    static void nineLineAgainstPerson() throws Exception {
        String uid = uid("S06");
        Card base = seed(uid);
        Card mine = base.copy();
        mine.add(ME, now(), Entry.VITALS, Card.attrs("pulse", "99"));
        mine.assess(ME, now(), Card.WHAT_STATUS, "EVACUATED");
        emu("requested", uid);   // what sending a 9-line does to the card
        check("S06 the emulator marked the card requested", waitFor(10, () -> emuCard(uid) != null && emuCard(uid).status() == Tccc.Status.EVAC_REQUESTED), "");
        send(mine);
        check("S06 a person's EVACUATED beats the automatic status on both", waitFor(20, () -> emuCard(uid).status() == Tccc.Status.EVACUATED
                && replica.get(uid).status() == Tccc.Status.EVACUATED), emuCard(uid).status() + " / " + replica.get(uid).status());
        check("S06 the vitals added meanwhile are kept", vitals(emuCard(uid)) == 2, "vitals=" + vitals(emuCard(uid)));
        converged("S06", uid);
    }

    static void withdraw() throws Exception {
        String uid = uid("S07");
        Card base = seed(uid);
        Card mine = base.copy();
        mine.add(ME, now(), Entry.VITALS, Card.attrs("pulse", "88"));
        emu("withdraw", uid);
        send(mine);
        check("S07 withdrawn on both, the late vitals kept inside", waitFor(20, () -> emuCard(uid) != null && emuCard(uid).isVoided() && vitals(emuCard(uid)) == 2
                && replica.get(uid).isVoided()), "emulator voided=" + (emuCard(uid) != null && emuCard(uid).isVoided()) + " second voided=" + replica.get(uid).isVoided());
        converged("S07", uid);
        // An old copy sent again must not bring the card back.
        send(base);
        Thread.sleep(4000);
        check("S07 an old copy does not bring it back", emuCard(uid).isVoided(), "");
    }

    static void olderVersion() throws Exception {
        String uid = uid("S08");
        // A casualty as a version without merging holds and sends it.
        Casualty old = new Casualty();
        old.uid = uid; old.rev = 3; old.updated = now(); old.editor = "OLD-1";
        old.lat = 25.0340; old.lon = 121.5645; old.name = "OLD CARD"; old.bloodType = "AB+";
        old.vitals.add(new Vitals(now() - 60_000).pulse(77));
        raw(CotCodec.toCot(old, now(), STALE));
        check("S08 an old-format casualty shows on the emulator unchanged", waitFor(15, () -> emuFile(uid) != null && emuCard(uid) == null
                && CotCodec.casualtyFromCot(emuFile(uid)).name.equals("OLD CARD")), "");
        emu("save", uid, "--es", "allergies", "latex");
        check("S08 editing it turns it into a card that merges", waitFor(15, () -> replica.containsKey(uid)), "");
        Casualty got = legacyOf(uid);
        check("S08 the older version would accept it back whole", got != null && old.isSupersededBy(got) && got.name.equals("OLD CARD")
                && got.allergies.equals("latex") && got.vitals.size() == 1, got == null ? "none" : "rev " + got.rev + " " + got.allergies);
        // The older version edits its whole-card copy and sends it.
        got.vitals.add(new Vitals(now()).pulse(66)); got.name = "OLD CARD 2";
        got.touch(now(), "OLD-1");
        raw(CotCodec.toCot(got, now(), STALE));
        check("S08 its edit is taken over, ours kept", waitFor(20, () -> {
            Casualty c = CardBridge.project(emuCard(uid));
            return c.vitals.size() == 2 && c.name.equals("OLD CARD 2") && c.allergies.equals("latex");
        }), describe(emuCard(uid)));
        check("S08 and sent on as a card", waitFor(15, () -> vitals(replica.get(uid)) == 2), "second=" + vitals(replica.get(uid)));
        converged("S08", uid);
    }

    static void staleCopyReplayed() throws Exception {
        String uid = uid("S09");
        Card old = seed(uid);
        emu("save", uid, "--ei", "pulse", "111");
        waitFor(15, () -> vitals(replica.get(uid)) == 2);
        int before = received.get(uid).size();
        send(old);   // a device that was away sends the card as it knew it
        check("S09 the emulator keeps the newer card", waitFor(5, () -> vitals(emuCard(uid)) == 2), "");
        check("S09 and answers with it, so the sender catches up", waitFor(15, () -> received.get(uid).size() > before), "events before=" + before + " after=" + received.get(uid).size());
        converged("S09", uid);
    }

    static void wrongClock() throws Exception {
        String uid = uid("S10");
        Card base = seed(uid);
        Card mine = base.copy();
        mine.set(ME, now() + 6 * 3_600_000L, CardBridge.BLOOD, "A+");   // this side's clock runs six hours fast
        send(mine);
        check("S10 the emulator shows the value written with a fast clock", waitFor(15, () -> emuCard(uid) != null && CardBridge.project(emuCard(uid)).bloodType.equals("A+")), "");
        emu("save", uid, "--es", "blood", "O-");   // written later, having seen it, with an earlier time
        check("S10 the later write wins on both despite its earlier time", waitFor(20, () -> emuCard(uid).fieldValues(CardBridge.BLOOD).equals(java.util.Collections.singletonList("O-"))
                && replica.get(uid).fieldValues(CardBridge.BLOOD).equals(java.util.Collections.singletonList("O-"))), String.valueOf(emuCard(uid).fieldValues(CardBridge.BLOOD)));
        converged("S10", uid);
    }

    static void markerMoved() throws Exception {
        String uid = uid("S11");
        Card card = seed(uid);
        // A device without the plugin drags the marker: the card unchanged, the point elsewhere.
        String xml = CardCot.toCot(card, now(), STALE).replaceFirst("lat=\"[^\"]*\"", "lat=\"25.0500000\"").replaceFirst("lon=\"[^\"]*\"", "lon=\"121.6000000\"");
        raw(xml);
        check("S11 the emulator takes the new position", waitFor(20, () -> emuCard(uid) != null && emuCard(uid).position().startsWith("25.0500000,121.6000000")),
                emuCard(uid) == null ? "none" : emuCard(uid).position());
        check("S11 and sends it on as part of the card", waitFor(15, () -> replica.get(uid).position().startsWith("25.0500000,121.6000000")), replica.get(uid).position());
        converged("S11", uid);
    }

    static void quietAfterConvergence() throws Exception {
        Map<String, Integer> before = new HashMap<>();
        synchronized (received) { for (String u : uids) before.put(u, received.containsKey(u) ? received.get(u).size() : 0); }
        Thread.sleep(10_000);
        int extra = 0;
        synchronized (received) { for (String u : uids) extra += (received.containsKey(u) ? received.get(u).size() : 0) - before.get(u); }
        check("S12 no card is sent back and forth once both sides agree (10 s)", extra == 0, "events in 10 s: " + extra);
    }

    static void handover() throws Exception {
        String uid = uid("S14");
        Card base = seed(uid);
        emu("handover", uid, "--es", "to", "AID-STN", "--es", "at", "ROLE1");
        check("S14 a handover on the emulator reaches the second sender", waitFor(20, () -> replica.get(uid).handovers().size() == 1
                && replica.get(uid).handovers().get(0).get("to").equals("AID-STN")), String.valueOf(replica.get(uid).handovers()));
        converged("S14", uid);
        // Both sides hand the casualty over without sight of the other.
        Card mine = replica.get(uid).copy();
        mine.handOver(ME, now(), "EVAC-1", "LZ", mine);
        emu("handover", uid, "--es", "to", "EVAC-2");
        send(mine);
        check("S14 two handovers made at the same time are both kept", waitFor(20, () -> emuCard(uid).handovers().size() == 2
                && replica.get(uid).handovers().size() == 2), emuCard(uid) == null ? "none" : String.valueOf(emuCard(uid).handovers()));
        converged("S14 with both", uid);
        emu("handover", uid, "--es", "to", "ROLE2");
        check("S14 the next handover settles it everywhere", waitFor(20, () -> replica.get(uid).handovers().size() == 1
                && emuCard(uid).handovers().size() == 1 && emuCard(uid).handovers().get(0).get("to").equals("ROLE2")), String.valueOf(replica.get(uid).handovers()));
        check("S14 the chain of four handovers is kept", emuCard(uid).live(Entry.HANDOVER).size() == 4, String.valueOf(emuCard(uid).live(Entry.HANDOVER).size()));
        check("S14 an earlier version reads the card as before", legacyOf(uid) != null && legacyOf(uid).name.equals("SEED"), "");
        converged("S14 after settling", uid);
    }

    /** A casualty as a version without merging holds and sends it. */
    static Casualty older(String uid, String name, int pulse) {
        Casualty c = new Casualty();
        c.uid = uid; c.rev = 2; c.updated = now(); c.editor = "OLD-1";
        c.lat = 25.0340; c.lon = 121.5645; c.name = name; c.bloodType = "A-";
        c.vitals.add(new Vitals(now() - 60_000).pulse(pulse));
        return c;
    }

    /** The event of a card written by a version newer than this one: the same, with a higher card version. */
    static String newerVersion(Card card) {
        String xml = CardCot.toCot(card, now(), STALE);
        Matcher m = Pattern.compile("(<__casualtykit_crdt[^>]*\\sv=\")(\\d+)\"").matcher(xml);
        if (!m.find()) throw new IllegalStateException("no card version in " + xml);
        return xml.substring(0, m.start(2)) + (Integer.parseInt(m.group(2)) + 1) + xml.substring(m.end(2));
    }

    static int eventsFor(String... ids) {
        int n = 0;
        synchronized (received) { for (String id : ids) { List<String> l = received.get(id); n += l == null ? 0 : l.size(); } }
        return n;
    }

    /** The settings' "update to the new format", run on this run's casualties only. */
    static void convertOnDevice() throws Exception {
        String a = uid("S15A"), b = uid("S15B"), n = uid("S15N");
        String ax = CotCodec.toCot(older(a, "CONV A", 71), now(), STALE), bx = CotCodec.toCot(older(b, "CONV B", 72), now(), STALE);
        Card newer = CardBridge.fromLegacy(older(n, "NEWER", 73));
        newer.add("probeN", now(), Entry.VITALS, Card.attrs("pulse", "74"));
        raw(ax); raw(bx); raw(newerVersion(newer));
        check("S15 two casualties of an earlier version and one of a newer version are stored as they came",
                waitFor(15, () -> emuFile(a) != null && emuCard(a) == null && emuFile(b) != null && emuCard(b) == null
                        && emuFile(n) != null && emuCard(n) == null), "");
        int before = eventsFor(a, b, n);
        emu("convert", "CASKIT-E2E-" + run + "-S15");
        check("S15 the earlier version's casualties become cards", waitFor(10, () -> emuCard(a) != null && emuCard(b) != null), "");
        check("S15 each is the card any other device converting it gets",
                emuCard(a).equals(CardBridge.fromLegacy(CotCodec.casualtyFromCot(ax))) && emuCard(b).equals(CardBridge.fromLegacy(CotCodec.casualtyFromCot(bx))), describe(emuCard(a)));
        check("S15 nothing on them changed", CardBridge.project(emuCard(a)).name.equals("CONV A") && vitals(emuCard(a)) == 1
                && CardBridge.project(emuCard(b)).bloodType.equals("A-"), describe(emuCard(a)));
        Casualty nOnEmu = CotCodec.casualtyFromCot(emuFile(n));
        check("S15 the newer version's casualty is left alone", emuCard(n) == null && nOnEmu != null && nOnEmu.name.equals("NEWER"), "");
        check("S15 and stored with its card, so a restart still knows it is a newer version's", CardCot.hasCard(emuFile(n)), "");
        Thread.sleep(10_000);
        check("S15 converting sends nothing (10 s)", eventsFor(a, b, n) == before, "events before=" + before + " after=" + eventsFor(a, b, n));

        // This side converts A the same way and edits it as a card.
        Card mine = CardBridge.fromLegacy(CotCodec.casualtyFromCot(ax));
        mine.add(ME, now(), Entry.VITALS, Card.attrs("pulse", "81"));
        send(mine);
        check("S15 a card edit of a converted casualty merges", waitFor(20, () -> vitals(emuCard(a)) == 2 && emuCard(a).conflictingFields().isEmpty()), describe(emuCard(a)));
        emu("save", a, "--ei", "pulse", "82");
        converged("S15A", a);
        // The earlier version edits its copy of B and sends it.
        Casualty ob = CotCodec.casualtyFromCot(bx);
        ob.vitals.add(new Vitals(now()).pulse(91)); ob.allergies = "latex";
        ob.touch(now(), "OLD-1");
        raw(CotCodec.toCot(ob, now(), STALE));
        check("S15 an earlier version's edit of a converted casualty is taken in, nothing to confirm", waitFor(20, () -> {
            Card c = emuCard(b);
            return vitals(c) == 2 && CardBridge.project(c).allergies.equals("latex") && c.conflictingFields().isEmpty();
        }), describe(emuCard(b)));
        check("S15 and sent on as a card the earlier version accepts", waitFor(15, () -> replica.containsKey(b) && vitals(replica.get(b)) == 2
                && ob.isSupersededBy(legacyOf(b))), "second=" + describe(replica.get(b)));
        converged("S15B", b);
    }

    /** What a screen shows of a casualty: its old-format event without the revision bookkeeping. */
    static String content(Casualty c) {
        Casualty x = CotCodec.casualtyFromCot(CotCodec.toCot(c, 1000, 1000));
        x.rev = 0; x.updated = 0; x.editor = "";
        return CotCodec.toCot(x, 1000, 1000);
    }
    static void save(String name, String text) throws Exception { Files.write(new File(outDir, name).toPath(), text.getBytes(StandardCharsets.UTF_8)); }
    static String load(String name) throws Exception { return new String(Files.readAllBytes(new File(outDir, name).toPath()), StandardCharsets.UTF_8); }
    /** The last event received for a card that carries no card: one an earlier version sent. */
    static String lastOlderEvent(String uid) {
        synchronized (received) {
            List<String> l = received.get(uid);
            if (l != null) for (int i = l.size() - 1; i >= 0; i--) if (!CardCot.hasCard(l.get(i))) return l.get(i);
            return null;
        }
    }

    /**
     * Run with the released earlier version (0.6.1) on the emulator instead of this one. It takes no
     * debug commands: this side sends, the file it stores is read back, and its one edit is made by
     * hand on its screen while this waits (up to 10 min). Leaves S16-card.cot and the earlier
     * version's own event real-older-edit.cot in the out dir for afterUpgradeFromOlder.
     */
    static void toRealOlderVersion() throws Exception {
        String uid = uid("S16");
        long t = now();
        Casualty start = new Casualty();
        start.uid = uid; start.lat = 25.0478; start.lon = 121.5170; start.name = "OLDPEER"; start.unit = "1-BN";
        Card card = new Card(uid);
        CardBridge.applyEdit(card, new Card(uid), start, ME, ME_CS, t);
        card.add(ME, t + 1, Entry.VITALS, Card.attrs("pulse", "101"));
        Entry wrong = card.add(ME, t + 2, Entry.VITALS, Card.attrs("pulse", "999"));
        card.voidEntry(ME, t + 3, wrong.id(), "removed");
        card.add(ME, t + 4, Entry.TX, Card.attrs("group", "M", "code", "TQ_EXTREMITY", "detail", "L leg"));
        card.handOver(ME, t + 5, "ROLE2", "LZ BLUE", card);
        Card other = card.copy();
        other.set("probeC", t + 6, CardBridge.BLOOD, "B+");
        card.set(ME, t + 6, CardBridge.BLOOD, "A+");
        card = Card.merge(card, other);
        send(card);
        final Card sent = card;
        check("S16 the earlier version stores the casualty as this version shows it, without the card",
                waitFor(30, () -> emuFile(uid) != null && !CardCot.hasCard(emuFile(uid))
                        && content(CotCodec.casualtyFromCot(emuFile(uid))).equals(content(CardBridge.project(sent)))),
                emuFile(uid) == null ? "no file" : "stored: " + content(CotCodec.casualtyFromCot(emuFile(uid))) + " | shown here: " + content(CardBridge.project(sent)));
        check("S16 the withdrawn record and the handover stay out of it", emuFile(uid) != null && CotCodec.casualtyFromCot(emuFile(uid)).vitals.size() == 1, "");

        card.add(ME, now(), Entry.VITALS, Card.attrs("pulse", "102"));
        send(card);
        check("S16 the earlier version takes the next card event too", waitFor(20, () -> CotCodec.casualtyFromCot(emuFile(uid)).vitals.size() == 2), "");
        check("S16 the earlier version is still running", !sh(adb(), "shell", "pidof", "com.atakmap.app.civ").trim().isEmpty(), "");

        int before = received.containsKey(uid) ? received.get(uid).size() : 0;
        say("WAITING up to 10 min: on the emulator, open casualty OLDPEER in CasualtyKit, change one thing and save.");
        boolean got = waitFor(600, () -> received.containsKey(uid) && received.get(uid).size() > before && lastOlderEvent(uid) != null);
        check("S16 an edit on the earlier version reaches this side", got, "");
        if (!got) return;
        String older = lastOlderEvent(uid);
        save("real-older-edit.cot", older);
        Casualty theirs = CotCodec.casualtyFromCot(older);
        Casualty shown = CardBridge.project(replica.get(uid));
        check("S16 it is the old format with a higher revision", !CardCot.hasCard(older) && theirs.rev > shown.rev, "rev " + theirs.rev + " vs " + shown.rev);
        say("the earlier version changed: " + content(theirs));

        Card mine = replica.get(uid).copy();
        List<String> conflictsBefore = mine.conflictingFields();
        CardBridge.absorb(mine, theirs);
        check("S16 taking it in keeps every record, the withdrawal and the handover",
                vitals(mine) == 2 && mine.live(Entry.TX).size() == 1 && mine.handovers().size() == 1 && mine.voided(Entry.VITALS).size() == 1, describe(mine));
        check("S16 and shows what the earlier version showed after its edit", content(CardBridge.project(mine)).equals(content(theirs)),
                "here: " + content(CardBridge.project(mine)));
        check("S16 with nothing new to confirm", mine.conflictingFields().equals(conflictsBefore), mine.conflictingFields() + " before " + conflictsBefore);
        send(mine);
        check("S16 the earlier version accepts what comes back", waitFor(20, () -> {
            Casualty c = CotCodec.casualtyFromCot(emuFile(uid));
            return c.rev > theirs.rev && content(c).equals(content(CardBridge.project(replica.get(uid))));
        }), "");
        save("S16-card.cot", CardCot.toCot(replica.get(uid), now(), STALE));
    }

    /**
     * Run after toRealOlderVersion, with this version installed again over what the earlier one
     * stored, and -De2e.run set to that run.
     */
    static void afterUpgradeFromOlder() throws Exception {
        String uid = uid("S16");
        Card ours = CardCot.fromCot(load("S16-card.cot"));
        synchronized (replica) { replica.put(uid, ours); }
        String file = emuFile(uid);
        check("S16 after the upgrade the casualty is still as the earlier version stored it", file != null && emuCard(uid) == null
                && content(CotCodec.casualtyFromCot(file)).equals(content(CardBridge.project(ours))), file == null ? "no file" : "");
        if (file == null) return;
        emu("convert", uid);
        check("S16 updating it to the new format makes the card any device would", waitFor(10, () -> emuCard(uid) != null)
                && emuCard(uid).equals(CardBridge.fromLegacy(CotCodec.casualtyFromCot(file))), describe(emuCard(uid)));
        send(ours);
        check("S16 this side's card merges into it without doubling a record", waitFor(20, () -> {
            Card c = emuCard(uid);
            return vitals(c) == vitals(ours) && c.live(Entry.TX).size() == 1 && c.handovers().size() == 1;
        }), "emulator: " + describe(emuCard(uid)) + " | ours: " + describe(ours));
        check("S16 nothing new to confirm", emuCard(uid).conflictingFields().equals(ours.conflictingFields()),
                emuCard(uid).conflictingFields() + " vs " + ours.conflictingFields());
        converged("S16 after the upgrade", uid);
    }

    /** Leaves a card with two blood types and two statuses, to look at on the emulator's screen. */
    static void conflictLeftForTheScreen() throws Exception {
        String uid = uid("S13");
        Card base = seed(uid);
        Card mine = base.copy();
        mine.set(ME, now(), CardBridge.BLOOD, "A+");
        mine.assess(ME, now(), Card.WHAT_STATUS, "EVACUATED");
        emu("save", uid, "--es", "blood", "B+", "--es", "status", "DECEASED");
        send(mine);
        check("S13 the card is left with a blood type and a status to confirm", waitFor(20, () -> emuCard(uid) != null
                && emuCard(uid).fieldValues(CardBridge.BLOOD).size() == 2 && emuCard(uid).conflict(Card.WHAT_STATUS)),
                emuCard(uid) == null ? "none" : emuCard(uid).fieldValues(CardBridge.BLOOD) + " " + emuCard(uid).conflictingFields());
    }

    // --------------------------------------------------------------- helpers

    interface Cond { boolean ok() throws Exception; }
    static boolean waitFor(int seconds, Cond c) throws Exception {
        long end = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < end) {
            try { if (c.ok()) return true; } catch (NullPointerException e) { /* not there yet */ }
            Thread.sleep(500);
        }
        try { return c.ok(); } catch (NullPointerException e) { return false; }
    }
    static long now() { return System.currentTimeMillis(); }
    static String uid(String tag) { String u = "CASKIT-E2E-" + run + "-" + tag; uids.add(u); return u; }
    static int vitals(Card c) { return c == null ? -1 : c.live(Entry.VITALS).size(); }
    static String describe(Card c) {
        if (c == null) return "no card";
        Casualty x = CardBridge.project(c);
        return "vitals=" + x.vitals.size() + " tx=" + x.treatments.size() + " name=" + x.name + " unit=" + x.unit + " allergies=" + x.allergies + " conflicts=" + c.conflictingFields();
    }

    /** A card created on the emulator that both sides hold; returned as this side holds it. */
    static Card seed(String uid) throws Exception {
        emu("new", uid, "--es", "name", "SEED", "--ei", "pulse", "120");
        if (!waitFor(15, () -> replica.containsKey(uid))) throw new IllegalStateException("card " + uid + " never arrived from the emulator");
        return replica.get(uid).copy();
    }

    static void converged(String tag, String uid) throws Exception {
        boolean ok = waitFor(15, () -> emuCard(uid) != null && emuCard(uid).equals(replica.get(uid)));
        check(tag + " emulator and second sender hold the same card", ok, ok ? "" : "emulator: " + describe(emuCard(uid)) + " | second: " + describe(replica.get(uid)));
    }

    static void check(String what, boolean ok, String detail) {
        if (ok) passed++; else failed++;
        say((ok ? "PASS  " : "FAIL  ") + what + (ok || detail.isEmpty() ? "" : "   [" + detail + "]"));
    }
    static void say(String s) { System.out.println(s); results.println(s); results.flush(); }

    static String[] adb() { return new String[] { "adb", "-s", adb }; }
    static String sh(String[] head, String... tail) throws Exception {
        List<String> cmd = new ArrayList<>(java.util.Arrays.asList(head));
        cmd.addAll(java.util.Arrays.asList(tail));
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        InputStream is = p.getInputStream();
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        p.waitFor();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }
    /** A debug command to the plugin on the emulator. */
    static void emu(String op, String uid, String... extras) throws Exception {
        List<String> t = new ArrayList<>(java.util.Arrays.asList("shell", "am", "broadcast", "-a", "io.github.vipersq.casualtykit.DEBUG", "--es", "op", op, "--es", "uid", uid));
        t.addAll(java.util.Arrays.asList(extras));
        sh(adb(), t.toArray(new String[0]));
        Thread.sleep(700);
    }
    /** The file the plugin stored for a card, or null. */
    static String emuFile(String uid) throws Exception {
        String s = sh(adb(), "exec-out", "cat", DIR + uid + ".cot");
        return s.contains("<event") ? s : null;
    }
    static Card emuCard(String uid) throws Exception { String f = emuFile(uid); return f == null ? null : CardCot.fromCot(f); }
    /** The last event received for a card, read as a version without merging would read it. */
    static Casualty legacyOf(String uid) {
        synchronized (received) {
            List<String> l = received.get(uid);
            return l == null || l.isEmpty() ? null : CotCodec.casualtyFromCot(l.get(l.size() - 1));
        }
    }

    static void send(Card card) throws Exception {
        card.callsign(ME, ME_CS);
        synchronized (replica) { Card r = replica.get(card.uid); replica.put(card.uid, r == null ? card.copy() : Card.merge(r, card)); }
        raw(CardCot.toCot(card, now(), STALE));
    }
    static synchronized void raw(String xml) throws Exception {
        events.println(">> " + xml); events.flush();
        out.write(xml.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    static void connect(String dpk, String host, int port) throws Exception {
        byte[] ca = null, client = null; String pref = "";
        try (ZipInputStream z = new ZipInputStream(Files.newInputStream(new File(dpk).toPath()))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192]; int n;
                while ((n = z.read(buf)) > 0) bos.write(buf, 0, n);
                if (e.getName().endsWith("caCert.p12")) ca = bos.toByteArray();
                else if (e.getName().endsWith("clientCert.p12")) client = bos.toByteArray();
                else if (e.getName().endsWith(".pref")) pref = new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
        }
        char[] caPw = prefValue(pref, "caPassword0"), clientPw = prefValue(pref, "clientPassword0");
        KeyStore ks = KeyStore.getInstance("PKCS12"); ks.load(new ByteArrayInputStream(client), clientPw);
        KeyStore ts = KeyStore.getInstance("PKCS12"); ts.load(new ByteArrayInputStream(ca), caPw);
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()); kmf.init(ks, clientPw);
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()); tmf.init(ts);
        // TLS 1.2 or 1.3 only: an explicit protocol, not "TLS", so SSL 3.0, TLS 1.0 and 1.1 are never negotiated.
        SSLContext ctx = SSLContext.getInstance("TLSv1.2"); ctx.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
        sock = (SSLSocket) ctx.getSocketFactory().createSocket(host, port);
        List<String> supported = List.of(sock.getSupportedProtocols());
        sock.setEnabledProtocols(List.of("TLSv1.3", "TLSv1.2").stream().filter(supported::contains).toArray(String[]::new));
        sock.startHandshake();
        out = sock.getOutputStream();
        Thread t = new Thread(SyncE2E::listen, "listen");
        t.setDaemon(true); t.start();
    }
    static char[] prefValue(String pref, String key) {
        Matcher m = Pattern.compile("key=\"" + key + "\"[^>]*>([^<]*)<").matcher(pref);
        if (!m.find()) throw new IllegalStateException("no " + key + " in the data package");
        return m.group(1).toCharArray();
    }

    /** Merge every card received, as a device would. */
    static void listen() {
        try {
            InputStream in = sock.getInputStream();
            StringBuilder sb = new StringBuilder();
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) {
                sb.append(new String(buf, 0, n, StandardCharsets.UTF_8));
                int end;
                while ((end = sb.indexOf("</event>")) >= 0) {
                    String xml = sb.substring(0, end + 8);
                    sb.delete(0, end + 8);
                    int start = xml.indexOf("<event");
                    if (start < 0) continue;
                    xml = xml.substring(start);
                    Matcher m = Pattern.compile("uid=[\"']([^\"']*)[\"']").matcher(xml);
                    if (!m.find() || !m.group(1).contains("-E2E-" + run + "-")) continue;
                    String uid = m.group(1);
                    synchronized (events) { events.println("<< " + xml); events.flush(); }
                    synchronized (received) {
                        if (!received.containsKey(uid)) received.put(uid, new ArrayList<String>());
                        received.get(uid).add(xml);
                    }
                    Card card = CardCot.fromCot(xml);
                    if (card != null) synchronized (replica) { Card r = replica.get(uid); replica.put(uid, r == null ? card : Card.merge(r, card)); }
                }
            }
        } catch (Exception e) {
            System.out.println("listener stopped: " + e);
        }
    }
}
