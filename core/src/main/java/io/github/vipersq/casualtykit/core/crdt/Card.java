package io.github.vipersq.casualtykit.core.crdt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;

import io.github.vipersq.casualtykit.core.Tccc;

/**
 * A casualty card as a state-based CRDT. {@link #merge} is commutative, associative and idempotent,
 * so devices that exchange whole cards in any order, any number of times, end with the same card
 * and nothing either of them wrote is dropped.
 *
 * <ul>
 * <li>Records (vitals, treatments, wounds, assessments, voids) are only added, keyed by id. A
 *     record written here has a dot. A record taken over from a card without dots, or seen as a
 *     change made on a device without the plugin, has none and is keyed by its content, so every
 *     device that takes over the same thing gets the same record.
 * <li>Fields (name, blood type, position ...) keep every value written without sight of the other,
 *     and drop a value once a device that saw it writes the field again.
 * <li>The version vector says which dots of each device a card has seen. It decides what is newer;
 *     device clocks only order values that are truly concurrent, and only for display.
 * </ul>
 *
 * An edit made on a screen replaces what that screen showed, not what arrived meanwhile: the edit
 * methods take the ids the editor had seen.
 */
public final class Card {
    /** Target of the void that withdraws the whole card. */
    public static final String WHOLE_CARD = "card";
    public static final String POS = "pos";
    public static final String WHAT_STATUS = "status", WHAT_PRECEDENCE = "precedence", WHAT_TBSA = "tbsa";

    public final String uid;
    final TreeMap<String, Long> vv = new TreeMap<>();
    /** Callsign last used by each device, for display only. */
    final TreeMap<String, String> names = new TreeMap<>();
    final TreeMap<String, Entry> entries = new TreeMap<>();
    final TreeMap<String, TreeMap<Dot, FieldValue>> fields = new TreeMap<>();
    /**
     * Values this card holds by dot only, by field: a program without the plugin dropped them when it
     * sent the card on, and the card says so ({@link CardCodec#HELD}). Held like any value, so they
     * are not taken for replaced; the value itself comes with the next whole copy.
     */
    final TreeMap<String, TreeSet<Dot>> lost = new TreeMap<>();
    /** Lower bound of the revision shown to versions that replace whole cards; see {@link #revision}. */
    long revFloor;

    public Card(String uid) { this.uid = uid; }

    public Card copy() { return merge(this, new Card(uid)); }

    // ------------------------------------------------------------------ merge

    public static Card merge(Card a, Card b) {
        if (!a.uid.equals(b.uid)) throw new IllegalArgumentException("different cards");
        Card out = new Card(a.uid);
        out.revFloor = Math.max(a.revFloor, b.revFloor);
        out.vv.putAll(a.vv);
        for (Map.Entry<String, Long> e : b.vv.entrySet()) out.sawUpTo(e.getKey(), e.getValue());
        out.names.putAll(a.names);
        for (Map.Entry<String, String> e : b.names.entrySet()) out.name(e.getKey(), e.getValue());
        out.entries.putAll(a.entries);
        for (Entry e : b.entries.values()) out.put(e);

        Set<String> all = new TreeSet<>(a.fields.keySet());
        all.addAll(b.fields.keySet()); all.addAll(a.lost.keySet()); all.addAll(b.lost.keySet());
        for (String name : all) {
            Set<Dot> ah = a.held(name), bh = b.held(name), kept = new TreeSet<>();
            // A value survives when the other side holds it too, or has not seen it yet. A value the
            // other side has seen and no longer holds was replaced there.
            for (Dot d : ah) if (bh.contains(d) || !b.seen(d)) kept.add(d);
            for (Dot d : bh) if (ah.contains(d) || !a.seen(d)) kept.add(d);
            // A field is only ever written again, never taken off a card. When one side has seen the
            // values of the other and holds none itself, its own got lost on the way.
            if (kept.isEmpty()) { kept.addAll(ah); kept.addAll(bh); }
            for (Dot d : kept) {
                FieldValue x = a.values(name).get(d), y = b.values(name).get(d);
                if (x != null) out.put(name, x);
                if (y != null) out.put(name, y);
                if (x == null && y == null) out.lose(name, d);
            }
        }
        return out;
    }

    /** The dots of the values this card holds for a field, those that got lost on the way included. */
    private Set<Dot> held(String field) {
        Set<Dot> out = new TreeSet<>(values(field).keySet());
        TreeSet<Dot> gone = lost.get(field);
        if (gone != null) out.addAll(gone);
        return out;
    }

    /** Hold a value by its dot only, unless the value itself is here. */
    void lose(String field, Dot d) {
        if (values(field).containsKey(d)) return;
        TreeSet<Dot> m = lost.get(field);
        if (m == null) lost.put(field, m = new TreeSet<>());
        m.add(d);
    }

    public boolean seen(Dot d) { Long n = vv.get(d.device); return n != null && n >= d.n; }

    void sawUpTo(String device, long n) { Long old = vv.get(device); if (old == null || old < n) vv.put(device, n); }
    /**
     * Two names for one device: every card keeps the same one. A device that has not edited the
     * card has no name on it: the name travels with the device's entry in the version vector.
     */
    void name(String device, String callsign) {
        String old = names.get(device);
        if (vv.containsKey(device) && callsign != null && !callsign.isEmpty() && (old == null || old.compareTo(callsign) < 0)) names.put(device, callsign);
    }
    void put(Entry e) { Entry old = entries.get(e.id()); entries.put(e.id(), old == null ? e : Entry.pick(old, e)); }
    void put(String field, FieldValue v) {
        TreeMap<Dot, FieldValue> m = fields.get(field);
        if (m == null) fields.put(field, m = new TreeMap<>());
        FieldValue old = m.get(v.dot);
        m.put(v.dot, old == null ? v : FieldValue.pick(old, v));
    }

    private TreeMap<Dot, FieldValue> values(String name) {
        TreeMap<Dot, FieldValue> m = fields.get(name);
        return m == null ? new TreeMap<Dot, FieldValue>() : m;
    }

    // ------------------------------------------------------------- local edits

    /**
     * The next dot of {@code device} on this card. Taken from the card itself, not from a counter
     * kept elsewhere, so a card that was removed from the device and came back continues correctly.
     *
     * A card can arrive that claims the last possible counter for this device. No dot is left under
     * that id, so the device goes on under a spare one; otherwise it could never edit the card again.
     */
    private Dot next(String device) {
        String id = device;
        for (int i = 2; vv.containsKey(id) && vv.get(id) == Long.MAX_VALUE; i++) id = spare(device, i);
        long n = vv.containsKey(id) ? vv.get(id) + 1 : 1;
        vv.put(id, n);
        return new Dot(id, n);
    }

    /** The {@code i}th id of a device, from 2; the first is the device id itself. */
    private static String spare(String device, int i) { return device + "-" + i; }

    /** Remember the callsign a device edits under. */
    public void callsign(String device, String callsign) {
        name(device, callsign);
        for (int i = 2; vv.containsKey(spare(device, i)); i++) name(spare(device, i), callsign);
    }

    public Entry add(String device, long time, String kind, Map<String, String> attrs) {
        check(kind, attrs);
        Entry e = new Entry(next(device), kind, time, attrs);
        entries.put(e.id(), e);
        return e;
    }

    /** The kind becomes an element name next to vv and f; d and t carry the dot and the time. */
    private static void check(String kind, Map<String, String> attrs) {
        if (!kind.matches("[a-z][a-z0-9_]*") || kind.equals("vv") || kind.equals("f")
                || attrs.containsKey("d") || attrs.containsKey("t"))
            throw new IllegalArgumentException("reserved name in " + kind + " " + attrs.keySet());
    }

    /**
     * Take over a record that has no dot: from a card of a version without dots, or a change made
     * on a device without the plugin. Not an edit by this device, so the version vector is untouched.
     */
    public Entry observe(String kind, long time, Map<String, String> attrs) {
        check(kind, attrs);
        Entry e = new Entry(null, kind, time, attrs);
        put(e);
        return e;
    }

    public Entry observeField(String field, long time, String value) {
        return observe(Entry.FIELD_SEEN, time, attrs("n", field, "v", value));
    }

    /** Withdraw one record. It stays on the card, and a voided record cannot be restored. */
    public Entry voidEntry(String device, long time, String targetId, String reason) {
        return add(device, time, Entry.VOID, attrs("target", targetId, "reason", reason));
    }

    /** Withdraw the whole card. Records added to it afterwards, or meanwhile elsewhere, are kept. */
    public Entry voidCard(String device, long time, String reason) {
        return add(device, time, Entry.VOID, attrs("target", WHOLE_CARD, "reason", reason));
    }

    /** Write a field, replacing every value this card holds for it. */
    public FieldValue set(String device, long time, String field, String value) { return set(device, time, field, value, this); }

    /**
     * Write a field from a screen that showed the card as {@code seen}. Only the values that screen
     * showed are replaced; a value that arrived meanwhile stays next to the new one as a conflict.
     */
    public FieldValue set(String device, long time, String field, String value, Card seen) {
        TreeMap<Dot, FieldValue> now = new TreeMap<>(values(field));
        Set<String> over = new TreeSet<>();
        for (FieldValue v : seen.values(field).values()) {
            now.remove(v.dot);
            for (String id : v.over.split(" ")) if (!id.isEmpty()) over.add(id);
        }
        for (Entry e : seen.entries.values()) if (e.kind.equals(Entry.FIELD_SEEN) && e.get("n").equals(field)) over.add(e.id());
        FieldValue v = new FieldValue(next(device), time, value, join(over));
        now.put(v.dot, v);
        fields.put(field, now);
        return v;
    }

    public FieldValue setPosition(String device, long time, double lat, double lon) {
        return set(device, time, POS, coord(lat) + "," + coord(lon));
    }

    /** A person's assessment of status, precedence or burned area, replacing the assessments in force. */
    public Entry assess(String device, long time, String what, String value) { return assess(device, time, what, value, this); }

    /** As {@link #assess}, from a screen that showed the card as {@code seen}. */
    public Entry assess(String device, long time, String what, String value, Card seen) {
        return assess(device, time, what, value, false, seen.heads(what));
    }

    private Entry assess(String device, long time, String what, String value, boolean auto, List<Entry> over) {
        return add(device, time, Entry.ASSESS, attrs("what", what, "v", value, "auto", auto ? "1" : null, Entry.OVER, ids(over)));
    }

    /**
     * A status the plugin sets by itself, as EVAC_REQUESTED when a 9-line is sent. It never moves
     * the status back: null, and nothing is added, when the card is already that far or further.
     * While people disagree about the status it replaces no person's assessment, so the conflict
     * stays for them to settle.
     */
    public Entry assessAuto(String device, long time, Tccc.Status value) {
        if (rank(status()) >= rank(value)) return null;
        List<Entry> over = new ArrayList<>();
        boolean conflict = conflict(WHAT_STATUS);
        for (Entry e : heads(WHAT_STATUS)) if (!conflict || isAuto(e)) over.add(e);
        return assess(device, time, WHAT_STATUS, value.name(), true, over);
    }

    /**
     * Undo an automatic status, as when a card is taken out of a request: back to ACTIVE, replacing
     * only the automatic assessment {@code autoId}. Null when that assessment is no longer in force.
     */
    public Entry revertAuto(String device, long time, String autoId) {
        Entry target = null;
        for (Entry e : heads(WHAT_STATUS)) if (e.id().equals(autoId) && isAuto(e)) target = e;
        if (target == null) return null;
        return assess(device, time, WHAT_STATUS, Tccc.Status.ACTIVE.name(), true, Collections.singletonList(target));
    }

    /** Undo every automatic EVAC_REQUESTED in force. True when the card had one. */
    public boolean revertAutoRequested(String device, long time) {
        boolean any = false;
        for (Entry e : heads(WHAT_STATUS))
            if (isAuto(e) && statusOf(e) == Tccc.Status.EVAC_REQUESTED) any |= revertAuto(device, time, e.id()) != null;
        return any;
    }

    /** Assess the burn of one body region, replacing the assessments of that region {@code seen} showed. */
    public Entry burn(String device, long time, Map<String, String> attrs, Card seen) {
        Map<String, String> a = new LinkedHashMap<>(attrs);
        String over = ids(seen.burnHeads(a.get("loc")));
        if (over != null) a.put(Entry.OVER, over);
        return add(device, time, Entry.BURN, a);
    }

    public Entry burn(String device, long time, String loc, String pct, String depth) {
        return burn(device, time, attrs("loc", loc, "pct", pct, "depth", depth), this);
    }

    /** Hand the casualty over to another team or place, replacing the handovers {@code seen} showed. */
    public Entry handOver(String device, long time, String toTeam, String atPlace, Card seen) {
        return handOver(device, time, toTeam, atPlace, null, seen);
    }

    /**
     * As {@link #handOver(String, long, String, String, Card)}, also naming the receiving device
     * when the team was picked from the ATAK contacts ({@code toUid}, null when typed).
     */
    public Entry handOver(String device, long time, String toTeam, String atPlace, String toUid, Card seen) {
        return add(device, time, Entry.HANDOVER, attrs("to", toTeam, "at", atPlace, Entry.TO_UID, toUid, Entry.OVER, ids(seen.handovers())));
    }

    /** Take the revision of a whole-card version into account, so the next one sent is above it. */
    public void raiseRevisionAbove(long rev) { revFloor = Math.max(revFloor, rev + 1); }

    // ------------------------------------------------------------- derived view

    public boolean isVoided() { return voided().contains(WHOLE_CARD); }

    /**
     * What a vitals, treatment, wound or burn record says, whatever its dot and whatever it replaced.
     * Wounds and burns carry no time of their own on a casualty, so the time one was written is left out.
     */
    static String recordKey(Entry e) {
        Map<String, String> a = new LinkedHashMap<>(e.attrs);
        a.remove(Entry.OVER);
        boolean timeless = e.kind.equals(Entry.WOUND) || e.kind.equals(Entry.BURN);
        return new Entry(null, e.kind, timeless ? 0 : e.time, a).hash();
    }
    private static boolean isRecord(Entry e) {
        return e.kind.equals(Entry.VITALS) || e.kind.equals(Entry.TX) || e.kind.equals(Entry.WOUND) || e.kind.equals(Entry.BURN);
    }

    /**
     * A record without a dot that says what a record with a dot says is a copy of that record: a
     * version that drops dots held the card and the copy was taken over from it, as when a device
     * that ran such a version updates. Shown once, as the record with the dot; voiding either is
     * voiding both. Ids of the copies, each with the ids of the records it copies.
     */
    private Map<String, List<String>> copies() {
        Map<String, List<String>> dotted = new TreeMap<>(), out = new TreeMap<>();
        for (Entry e : entries.values()) if (e.dot != null && isRecord(e)) {
            String k = recordKey(e);
            if (!dotted.containsKey(k)) dotted.put(k, new ArrayList<String>());
            dotted.get(k).add(e.id());
        }
        if (dotted.isEmpty()) return out;
        for (Entry e : entries.values()) if (e.dot == null && isRecord(e)) {
            List<String> of = dotted.get(recordKey(e));
            if (of != null) out.put(e.id(), of);
        }
        return out;
    }

    private Set<String> voided() { return voided(copies()); }

    private Set<String> voided(Map<String, List<String>> copies) {
        Set<String> out = new TreeSet<>();
        for (Entry e : entries.values()) if (Entry.VOID.equals(e.kind)) out.add(e.get("target"));
        // Voiding a copy voids the record it copies, unless that record is a correction of the copy:
        // a time corrected and then put back is the same content again, and must stay.
        for (Map.Entry<String, List<String>> c : copies.entrySet()) if (out.contains(c.getKey()))
            for (String d : c.getValue()) if (!corrects(d, c.getKey())) out.add(d);
        return out;
    }

    /** True when record {@code id} corrects record {@code earlier}, directly or through other corrections. */
    private boolean corrects(String id, String earlier) {
        Set<String> walked = new TreeSet<>();
        List<String> todo = new ArrayList<>(Collections.singletonList(id));
        while (!todo.isEmpty()) {
            Entry e = entries.get(todo.remove(todo.size() - 1));
            if (e == null || !isCorrectable(e) || !walked.add(e.id())) continue;
            for (String o : e.get(Entry.OVER).split(" ")) {
                if (o.isEmpty()) continue;
                if (o.equals(earlier)) return true;
                todo.add(o);
            }
        }
        return false;
    }

    private static boolean isCorrectable(Entry e) { return e.kind.equals(Entry.VITALS) || e.kind.equals(Entry.TX) || e.kind.equals(Entry.ATT); }

    /** Records of one kind that have not been voided, oldest first. Of attachments, those shown: one for each file. */
    public List<Entry> live(String kind) {
        if (kind.equals(Entry.ATT)) return shownAttachments();
        Map<String, List<String>> copies = copies();
        Set<String> voided = voided(copies);
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries.values()) if (e.kind.equals(kind) && !voided.contains(e.id()) && !copies.containsKey(e.id())) out.add(e);
        if (kind.equals(Entry.VITALS) || kind.equals(Entry.TX)) out.removeAll(outdatedCorrections(out));
        Collections.sort(out, BY_TIME);
        return out;
    }

    /**
     * Two devices that corrected the time of the same record without sight of each other leave two
     * corrections of it. Only the one written last stays, the same on every device, so the record
     * is not counted twice; the others are returned.
     */
    private List<Entry> outdatedCorrections(List<Entry> records) {
        Map<String, Entry> kept = new TreeMap<>();
        List<Entry> out = new ArrayList<>();
        Map<String, Long> retimeVoidTimes = null;
        for (Entry e : records) {
            if (e.get(Entry.OVER).isEmpty()) continue;
            String root = original(e).id();
            Entry other = kept.get(root);
            if (other == null) { kept.put(root, e); continue; }
            if (retimeVoidTimes == null) retimeVoidTimes = indexCorrectionVoids();
            long we = writtenAt(e, retimeVoidTimes), wo = writtenAt(other, retimeVoidTimes);
            boolean eWins = we != wo ? we > wo : e.id().compareTo(other.id()) > 0;
            out.add(eWins ? other : e);
            if (eWins) kept.put(root, e);
        }
        return out;
    }

    /**
     * The attachments of this card that were not removed, with those a caption change replaced when
     * {@code replaced}. Removing wins over a caption changed meanwhile on another device: an
     * attachment is gone when it, or any it replaced, was removed. A corrected time outlives a
     * removal instead, but a photo someone took off a card must not come back.
     */
    private List<Entry> attachments(boolean replaced) {
        Set<String> recaptioned = new TreeSet<>(), removed = new TreeSet<>();
        for (Entry e : entries.values())
            if (Entry.VOID.equals(e.kind)) (Entry.CAPTION.equals(e.get("reason")) ? recaptioned : removed).add(e.get("target"));
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries.values()) {
            if (!e.kind.equals(Entry.ATT) || !replaced && recaptioned.contains(e.id())) continue;
            if (!removed.contains(e.id()) && !correctsAny(e, removed)) out.add(e);
        }
        return out;
    }

    /** True when {@code e} replaced one of the records {@code ids}, directly or through others. */
    private boolean correctsAny(Entry e, Set<String> ids) {
        Set<String> walked = new TreeSet<>();
        List<Entry> todo = new ArrayList<>(Collections.singletonList(e));
        while (!todo.isEmpty()) {
            Entry at = todo.remove(todo.size() - 1);
            if (at == null || !walked.add(at.id())) continue;
            for (String o : at.get(Entry.OVER).split(" ")) {
                if (ids.contains(o)) return true;
                if (!o.isEmpty()) todo.add(entries.get(o));
            }
        }
        return false;
    }

    /** The attachments of one file that were not removed; those a caption change replaced too when {@code replaced}. */
    List<Entry> attachmentsOf(String sha, boolean replaced) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : attachments(replaced)) if (e.get("sha").equals(sha)) out.add(e);
        return out;
    }

    /**
     * One attachment for each file, oldest first. A file has two when two devices added it, or
     * changed its caption without sight of each other. The one whose caption was written last is
     * shown, the same on every device; one never given a caption gives way to one that was.
     */
    private List<Entry> shownAttachments() {
        Map<String, Entry> of = new TreeMap<>();
        Map<String, Long> voidTimes = indexCorrectionVoids();
        for (Entry e : attachments(false)) {
            // One without a hash names no file; it is kept apart rather than hiding another.
            String file = e.get("sha").isEmpty() ? "?" + e.id() : e.get("sha");
            Entry other = of.get(file);
            if (other == null || captionedAfter(e, other, voidTimes)) of.put(file, e);
        }
        List<Entry> out = new ArrayList<>(of.values());
        Collections.sort(out, BY_TIME);
        return out;
    }

    private boolean captionedAfter(Entry a, Entry b, Map<String, Long> voidTimes) {
        boolean ca = !a.get("cap").isEmpty() || !a.get(Entry.OVER).isEmpty(), cb = !b.get("cap").isEmpty() || !b.get(Entry.OVER).isEmpty();
        if (ca != cb) return ca;
        long wa = writtenAt(a, voidTimes), wb = writtenAt(b, voidTimes);
        return wa != wb ? wa > wb : a.id().compareTo(b.id()) > 0;
    }

    /** Single-pass index of the voids that came with a correction: (device, target) -> latest void time. */
    private Map<String, Long> indexCorrectionVoids() {
        Map<String, Long> map = new java.util.HashMap<>();
        for (Entry v : entries.values()) {
            if (!Entry.VOID.equals(v.kind) || v.dot == null) continue;
            if (!Entry.RETIME.equals(v.get("reason")) && !Entry.CAPTION.equals(v.get("reason"))) continue;
            String k = v.dot.device + "\u0000" + v.get("target");
            Long prev = map.get(k);
            if (prev == null || v.time > prev) map.put(k, v.time);
        }
        return map;
    }

    /** When a correction was written: the time of the void that came with it, or its own time. */
    private long writtenAt(Entry correction, Map<String, Long> retimeVoidTimes) {
        if (correction.dot == null) return correction.time;
        long t = Long.MIN_VALUE;
        String prefix = correction.dot.device + "\u0000";
        for (String target : correction.get(Entry.OVER).split(" ")) {
            if (target.isEmpty()) continue;
            Long vt = retimeVoidTimes.get(prefix + target);
            if (vt != null && vt > t) t = vt;
        }
        return t == Long.MIN_VALUE ? correction.time : t;
    }

    /** The record whose time, or for an attachment whose caption, {@code e} changed; null when it changed none. */
    public Entry correctedFrom(Entry e) {
        if (!isCorrectable(e)) return null;
        for (String o : e.get(Entry.OVER).split(" ")) {
            Entry x = entries.get(o);
            if (x != null) return x;
        }
        return null;
    }

    /** The first record of a chain of corrections: {@code e} itself when it corrects nothing. For an attachment, who added it. */
    public Entry original(Entry e) {
        Set<String> walked = new TreeSet<>();
        Entry at = e;
        for (Entry up = correctedFrom(at); up != null && walked.add(up.id()); up = correctedFrom(at)) at = up;
        return at;
    }

    /** True when {@code e} was withdrawn because its time was corrected, rather than removed. */
    public boolean isRetimed(Entry e) {
        Entry v = voidOf(e);
        return v != null && Entry.RETIME.equals(v.get("reason"));
    }

    /** Every record that was voided, so a screen can show it struck through. */
    public List<Entry> voidedEntries() {
        Map<String, List<String>> copies = copies();
        Set<String> voided = voided(copies);
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries.values()) if (voided.contains(e.id()) && !copies.containsKey(e.id())) out.add(e);
        return out;
    }

    /** The voided records of one kind, oldest first. */
    public List<Entry> voided(String kind) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : voidedEntries()) if (e.kind.equals(kind)) out.add(e);
        Collections.sort(out, BY_TIME);
        return out;
    }

    /** The record that voided {@code record}, the earliest if several did; null when it is in force. */
    public Entry voidOf(Entry record) {
        Set<String> ids = new TreeSet<>(Collections.singleton(record.id()));
        for (Map.Entry<String, List<String>> c : copies().entrySet())
            if (c.getValue().contains(record.id()) && !corrects(record.id(), c.getKey())) ids.add(c.getKey());
        Entry first = null;
        for (Entry e : entries.values())
            if (Entry.VOID.equals(e.kind) && ids.contains(e.get("target")) && (first == null || BY_TIME.compare(e, first) < 0)) first = e;
        return first;
    }

    /** Of {@code group}, the records no other record of the group replaces. More than one means a conflict. */
    private static List<Entry> heads(List<Entry> group) {
        Set<String> replaced = new TreeSet<>();
        for (Entry e : group) Collections.addAll(replaced, e.get(Entry.OVER).split(" "));
        List<Entry> out = new ArrayList<>();
        for (Entry e : group) if (!replaced.contains(e.id())) out.add(e);
        return out;
    }

    /** The assessments of {@code what} in force. A voided assessment gives way to the one it replaced. */
    public List<Entry> heads(String what) {
        List<Entry> group = new ArrayList<>();
        for (Entry e : live(Entry.ASSESS)) if (e.get("what").equals(what)) group.add(e);
        return heads(group);
    }

    public List<Entry> burnHeads(String loc) {
        List<Entry> group = new ArrayList<>();
        for (Entry e : live(Entry.BURN)) if (e.get("loc").equals(loc)) group.add(e);
        return heads(group);
    }

    /** Burn assessments in force by region. A region with two has concurrent assessments. */
    public SortedMap<String, List<Entry>> burns() {
        SortedMap<String, List<Entry>> out = new TreeMap<>();
        for (Entry e : live(Entry.BURN)) if (!out.containsKey(e.get("loc"))) out.put(e.get("loc"), burnHeads(e.get("loc")));
        return out;
    }

    /** The handovers in force; two means two teams took the casualty over at the same time. */
    public List<Entry> handovers() { return heads(live(Entry.HANDOVER)); }

    /** The latest of {@code es}, or null. Every device picks the same one. */
    public static Entry latest(Collection<Entry> es) {
        Entry best = null;
        for (Entry e : es) if (best == null || BY_TIME.compare(e, best) > 0) best = e;
        return best;
    }

    /**
     * The status every device shows for this card. A person's assessment beats an automatic one
     * made without sight of it; among several the latest counts. With only automatic assessments
     * the one furthest along counts, so a card another request still lists stays requested.
     */
    public Tccc.Status status() {
        List<Entry> heads = heads(WHAT_STATUS);
        Entry best = null;
        for (Entry e : heads) if (!isAuto(e) && (best == null || BY_TIME.compare(e, best) > 0)) best = e;
        if (best == null) for (Entry e : heads) if (best == null || rank(statusOf(e)) > rank(statusOf(best))
                || (rank(statusOf(e)) == rank(statusOf(best)) && BY_TIME.compare(e, best) > 0)) best = e;
        return best == null ? Tccc.Status.ACTIVE : statusOf(best);
    }

    /** The precedence every device shows: with concurrent assessments, the most urgent. */
    public Tccc.Precedence precedence() {
        Tccc.Precedence best = null;
        for (Entry e : heads(WHAT_PRECEDENCE)) {
            Tccc.Precedence p = en(Tccc.Precedence.class, e.get("v"), Tccc.Precedence.ROUTINE);
            if (best == null || p.compareTo(best) < 0) best = p;
        }
        return best == null ? Tccc.Precedence.ROUTINE : best;
    }

    /** The values people gave for {@code what} that are in force; more than one is for them to settle. */
    public List<String> conflicting(String what) {
        Set<String> out = new TreeSet<>();
        for (Entry e : heads(what)) if (!isAuto(e)) out.add(e.get("v"));
        return out.size() > 1 ? new ArrayList<>(out) : new ArrayList<String>();
    }

    public boolean conflict(String what) { return !conflicting(what).isEmpty(); }

    /**
     * The candidates for a field, latest first: the values written here and the values taken over
     * without a dot that no written value replaced.
     */
    private List<FieldValue> candidates(String field) {
        List<FieldValue> out = new ArrayList<>(values(field).values());
        Set<String> replaced = new TreeSet<>();
        for (FieldValue v : out) Collections.addAll(replaced, v.over.split(" "));
        for (Entry e : live(Entry.FIELD_SEEN))
            if (e.get("n").equals(field) && !replaced.contains(e.id())) out.add(new FieldValue(null, e.time, e.get("v"), e.id()));
        Collections.sort(out, new Comparator<FieldValue>() {
            @Override public int compare(FieldValue x, FieldValue y) {
                return x.time != y.time ? (y.time < x.time ? -1 : 1) : key(y).compareTo(key(x));
            }
        });
        return out;
    }
    private static String key(FieldValue v) { return v.dot == null ? v.over : v.dot.toString(); }

    /**
     * The different values a field holds for people to settle, latest first; more than one is a
     * conflict. Only values written with sight of the card count. A value taken over without a
     * dot, from an older version or a marker found elsewhere, is that side's whole-card copy: the
     * latest by time is shown, as that version would, and it does not ask anyone to confirm.
     */
    public List<String> fieldValues(String field) {
        List<FieldValue> all = candidates(field);
        List<String> out = new ArrayList<>();
        for (FieldValue v : all) if (v.dot != null && !out.contains(v.value)) out.add(v.value);
        if (out.size() > 1) {
            if (all.get(0).dot == null && !out.contains(all.get(0).value)) out.add(0, all.get(0).value);
            return out;
        }
        out.clear();
        if (!all.isEmpty()) out.add(all.get(0).value);
        return out;
    }

    /** The values written for a field that no other value replaced, latest first; with who wrote them in the dot. */
    List<FieldValue> written(String field) {
        List<FieldValue> out = new ArrayList<>();
        for (FieldValue v : candidates(field)) if (v.dot != null) out.add(v);
        return out;
    }

    /**
     * This card with the fields and assessments in {@code items} as they are on {@code earlier}, an
     * older state of it. Only to be given as the card a screen showed; it must not be stored as the card or merged,
     * because it says it has seen edits that it no longer holds.
     */
    Card withItemsOf(Card earlier, Set<String> items) {
        Card out = copy();
        for (String f : items) {
            TreeMap<Dot, FieldValue> was = earlier.fields.get(f);
            if (was == null) out.fields.remove(f); else out.fields.put(f, new TreeMap<>(was));
        }
        for (Entry e : entries.values()) {
            boolean of = e.kind.equals(Entry.FIELD_SEEN) ? items.contains(e.get("n"))
                    : e.kind.equals(Entry.ASSESS) && items.contains(e.get("what"));
            if (of && !earlier.entries.containsKey(e.id())) out.entries.remove(e.id());
        }
        return out;
    }

    /** The value every device shows for a field: the latest, then the greater id. Empty when unset. */
    public String field(String field) {
        List<FieldValue> v = candidates(field);
        return v.isEmpty() ? "" : v.get(0).value;
    }

    public boolean has(String field) { return !candidates(field).isEmpty(); }

    /** Fields that hold more than one value. */
    public List<String> conflictingFields() {
        Set<String> names = new TreeSet<>(fields.keySet());
        for (Entry e : live(Entry.FIELD_SEEN)) names.add(e.get("n"));
        List<String> out = new ArrayList<>();
        for (String n : names) if (fieldValues(n).size() > 1) out.add(n);
        return out;
    }

    /** The position every device shows, as {@code lat,lon}; empty when unset. */
    public String position() { return field(POS); }

    /** The latest time on the card: a clock reading, good for display and for ordering takeovers only. */
    public long latestTime() {
        long t = 0;
        for (Entry e : entries.values()) t = Math.max(t, e.time);
        for (TreeMap<Dot, FieldValue> m : fields.values()) for (FieldValue v : m.values()) t = Math.max(t, v.time);
        return t;
    }

    /**
     * A revision for versions that replace whole cards by the higher revision: it grows with every
     * edit and with every merge that brings one in, and is above any revision taken over.
     */
    public long revision() {
        long n = revFloor;
        for (long v : vv.values()) n += v;
        return n;
    }

    /** Callsign of the device that wrote the latest thing on the card; empty when nothing has a dot. */
    public String lastEditor() {
        Dot best = lastEditDot();
        return best == null ? "" : callsignOf(best.device);
    }

    /** Time of the newest edit made on a device, as {@link #lastEditor} picks it; 0 when none. */
    public long lastEditTime() {
        Dot best = lastEditDot();
        if (best == null) return 0;
        for (Entry e : entries.values()) if (best.equals(e.dot)) return e.time;
        for (TreeMap<Dot, FieldValue> m : fields.values()) { FieldValue v = m.get(best); if (v != null) return v.time; }
        return 0;
    }

    private Dot lastEditDot() {
        long t = Long.MIN_VALUE; Dot best = null;
        for (Entry e : entries.values()) if (e.dot != null && (e.time > t || (e.time == t && e.dot.compareTo(best) > 0))) { t = e.time; best = e.dot; }
        for (TreeMap<Dot, FieldValue> m : fields.values()) for (FieldValue v : m.values())
            if (v.time > t || (v.time == t && (best == null || v.dot.compareTo(best) > 0))) { t = v.time; best = v.dot; }
        return best;
    }

    /** Callsign of a device, or the device id when it gave none. */
    public String callsignOf(String device) { String n = names.get(device); return n == null ? device : n; }

    public SortedMap<String, Long> versionVector() { return Collections.unmodifiableSortedMap(vv); }
    public Collection<Entry> entries() { return Collections.unmodifiableCollection(entries.values()); }
    public int size() { return entries.size(); }

    // ------------------------------------------------------------------ helpers

    private static final Comparator<Entry> BY_TIME = new Comparator<Entry>() {
        @Override public int compare(Entry a, Entry b) { return a.time != b.time ? (a.time < b.time ? -1 : 1) : a.id().compareTo(b.id()); }
    };
    static boolean isAuto(Entry e) { return "1".equals(e.get("auto")); }
    private static Tccc.Status statusOf(Entry e) { return en(Tccc.Status.class, e.get("v"), Tccc.Status.ACTIVE); }
    /** How far along a status is: on scene, evacuation requested, then every status that left the scene. */
    private static int rank(Tccc.Status s) { return s == Tccc.Status.ACTIVE ? 0 : s == Tccc.Status.EVAC_REQUESTED ? 1 : 2; }
    static <T extends Enum<T>> T en(Class<T> c, String s, T def) {
        try { return Enum.valueOf(c, s); } catch (IllegalArgumentException x) { return def; }
    }
    private static String ids(List<Entry> es) {
        Set<String> s = new TreeSet<>();
        for (Entry e : es) s.add(e.id());
        return s.isEmpty() ? null : join(s);
    }
    static String join(Collection<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) sb.append(sb.length() == 0 ? "" : " ").append(p);
        return sb.toString();
    }
    public static String coord(double v) { return String.format(Locale.US, "%.7f", v); }

    /** Builds an attribute map from name, value pairs; a null value leaves the attribute out. */
    public static Map<String, String> attrs(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) if (kv[i + 1] != null) m.put(kv[i], kv[i + 1]);
        return m;
    }

    /** The same text for the same card on every device. */
    public String canonical() {
        StringBuilder sb = new StringBuilder(uid).append('\n').append("rev ").append(revFloor).append('\n');
        for (Map.Entry<String, Long> e : vv.entrySet()) sb.append("vv ").append(e.getKey()).append(' ').append(e.getValue()).append('\n');
        for (Map.Entry<String, String> e : names.entrySet()) sb.append("cs ").append(e.getKey()).append(' ').append(e.getValue()).append('\n');
        for (Map.Entry<String, TreeMap<Dot, FieldValue>> f : fields.entrySet())
            for (FieldValue v : f.getValue().values()) sb.append("f ").append(f.getKey()).append(' ').append(v.canonical()).append('\n');
        for (Map.Entry<String, TreeSet<Dot>> f : lost.entrySet())
            for (Dot d : f.getValue()) sb.append("lost ").append(f.getKey()).append(' ').append(d).append('\n');
        for (Map.Entry<String, Entry> e : entries.entrySet()) sb.append("e ").append(e.getKey()).append(' ').append(e.getValue().canonical()).append('\n');
        return sb.toString();
    }

    @Override public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Card)) return false;
        Card other = (Card) o;
        return revFloor == other.revFloor && uid.equals(other.uid)
                && vv.equals(other.vv) && names.equals(other.names)
                && fields.equals(other.fields) && lost.equals(other.lost) && entries.equals(other.entries);
    }
    @Override public int hashCode() { return java.util.Objects.hash(uid, revFloor, vv, names, fields, lost, entries); }
    @Override public String toString() { return canonical(); }
}
