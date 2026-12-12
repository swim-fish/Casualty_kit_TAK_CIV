package io.github.vipersq.casualtykit.core.crdt;

import java.util.ArrayList;
import java.util.Collections;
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
 * <li>Records (vitals, treatments, wounds, notes, assessments, voids) are only added, keyed by dot.
 * <li>Fields (name, blood type, position ...) keep every value written without sight of the other,
 *     and drop a value once a device that saw it writes the field again.
 * <li>The version vector says which dots of each device a card has seen. It decides what is newer;
 *     device clocks only order values that are truly concurrent, and only for display.
 * </ul>
 *
 * A local edit must be applied to the card as the store holds it at that moment, never to a copy
 * taken when a screen opened.
 */
public final class Card {
    /** Target of the void that withdraws the whole card. */
    public static final String WHOLE_CARD = "card";
    public static final String POS = "pos";
    public static final String WHAT_STATUS = "status", WHAT_PRECEDENCE = "precedence", WHAT_TBSA = "tbsa";

    public final String uid;
    final TreeMap<String, Long> vv = new TreeMap<>();
    final TreeMap<Dot, Entry> entries = new TreeMap<>();
    final TreeMap<String, TreeMap<Dot, FieldValue>> fields = new TreeMap<>();
    /** Observations of changes made on devices without the plugin, by content id. Not counted in {@link #vv}. */
    final TreeMap<String, Entry> ext = new TreeMap<>();

    public Card(String uid) { this.uid = uid; }

    public Card copy() { return merge(this, new Card(uid)); }

    // ------------------------------------------------------------------ merge

    public static Card merge(Card a, Card b) {
        if (!a.uid.equals(b.uid)) throw new IllegalArgumentException("different cards");
        Card out = new Card(a.uid);
        out.vv.putAll(a.vv);
        for (Map.Entry<String, Long> e : b.vv.entrySet()) out.vv.merge(e.getKey(), e.getValue(), Math::max);
        out.entries.putAll(a.entries);
        for (Entry e : b.entries.values()) out.entries.merge(e.dot, e, Entry::pick);
        out.ext.putAll(a.ext);
        for (Map.Entry<String, Entry> e : b.ext.entrySet()) out.ext.merge(e.getKey(), e.getValue(), Entry::pick);

        Set<String> names = new TreeSet<>(a.fields.keySet());
        names.addAll(b.fields.keySet());
        for (String name : names) {
            TreeMap<Dot, FieldValue> av = a.values(name), bv = b.values(name), kept = new TreeMap<>();
            // A value survives when the other side holds it too, or has not seen it yet. A value the
            // other side has seen and no longer holds was replaced there.
            for (FieldValue v : av.values()) {
                FieldValue other = bv.get(v.dot);
                if (other != null) kept.put(v.dot, FieldValue.pick(v, other));
                else if (!b.seen(v.dot)) kept.put(v.dot, v);
            }
            for (FieldValue v : bv.values()) if (!av.containsKey(v.dot) && !a.seen(v.dot)) kept.put(v.dot, v);
            if (!kept.isEmpty()) out.fields.put(name, kept);
        }
        return out;
    }

    public boolean seen(Dot d) { Long n = vv.get(d.device); return n != null && n >= d.n; }

    private TreeMap<Dot, FieldValue> values(String name) {
        TreeMap<Dot, FieldValue> m = fields.get(name);
        return m == null ? new TreeMap<Dot, FieldValue>() : m;
    }

    // ------------------------------------------------------------- local edits

    /**
     * The next dot of {@code device} on this card. Taken from the card itself, not from a counter
     * kept elsewhere, so a card that was removed from the device and came back continues correctly.
     */
    private Dot next(String device) {
        long n = vv.containsKey(device) ? vv.get(device) + 1 : 1;
        vv.put(device, n);
        return new Dot(device, n);
    }

    public Entry add(String device, long time, String kind, Map<String, String> attrs) {
        // The kind becomes an element name next to vv, f and ext; d and t carry the dot and the time.
        if (!kind.matches("[a-z][a-z0-9_]*") || kind.equals("vv") || kind.equals("f") || kind.equals("ext")
                || attrs.containsKey("d") || attrs.containsKey("t"))
            throw new IllegalArgumentException("reserved name in " + kind + " " + attrs.keySet());
        Entry e = new Entry(next(device), kind, time, attrs);
        entries.put(e.dot, e);
        return e;
    }

    /** Withdraw one record. It stays on the card, and a voided record cannot be restored. */
    public Entry voidEntry(String device, long time, Dot target, String reason) {
        return add(device, time, Entry.VOID, attrs("target", target.toString(), "reason", reason));
    }

    /** Withdraw the whole card. Records added to it afterwards, or meanwhile elsewhere, are kept. */
    public Entry voidCard(String device, long time, String reason) {
        return add(device, time, Entry.VOID, attrs("target", WHOLE_CARD, "reason", reason));
    }

    /** Write a field. The new value replaces every value this card holds for it. */
    public FieldValue set(String device, long time, String field, String value) { return set(device, time, field, value, ""); }

    private FieldValue set(String device, long time, String field, String value, String over) {
        FieldValue v = new FieldValue(next(device), time, value, over);
        TreeMap<Dot, FieldValue> m = new TreeMap<>();
        m.put(v.dot, v);
        fields.put(field, m);
        return v;
    }

    /** Move the casualty. Replaces the positions held, and the outside observations seen so far. */
    public FieldValue setPosition(String device, long time, double lat, double lon) {
        StringBuilder over = new StringBuilder();
        for (Map.Entry<String, Entry> e : ext.entrySet())
            if (POS.equals(e.getValue().kind)) over.append(over.length() == 0 ? "" : " ").append(e.getKey());
        return set(device, time, POS, coord(lat) + "," + coord(lon), over.toString());
    }

    /** A person's assessment of status, precedence or burned area. Replaces the assessments in force. */
    public Entry assess(String device, long time, String what, String value) { return assess(device, time, what, value, false, heads(what)); }

    private Entry assess(String device, long time, String what, String value, boolean auto, List<Entry> over) {
        return add(device, time, Entry.ASSESS, attrs("what", what, "v", value, "auto", auto ? "1" : null, Entry.OVER, dots(over)));
    }

    /**
     * A status the plugin sets by itself, as EVAC_REQUESTED when a 9-line is sent. It never moves
     * the status back: null, and nothing is added, when the card is already that far or further.
     * While people disagree about the status it replaces no person's assessment, so the conflict
     * stays for them to settle.
     */
    public Entry assessAuto(String device, long time, Tccc.Status value) {
        if (rank(status()) >= rank(value)) return null;
        List<Entry> over = heads(WHAT_STATUS);
        if (conflict(WHAT_STATUS)) for (java.util.Iterator<Entry> i = over.iterator(); i.hasNext(); ) if (!isAuto(i.next())) i.remove();
        return assess(device, time, WHAT_STATUS, value.name(), true, over);
    }

    /**
     * Undo an automatic status, as when a card is taken out of a request: back to ACTIVE, replacing
     * only the automatic assessment {@code auto}. Null when that assessment is no longer in force.
     */
    public Entry revertAuto(String device, long time, Dot auto) {
        Entry target = null;
        for (Entry e : heads(WHAT_STATUS)) if (e.dot.equals(auto) && isAuto(e)) target = e;
        if (target == null) return null;
        return assess(device, time, WHAT_STATUS, Tccc.Status.ACTIVE.name(), true, Collections.singletonList(target));
    }

    /** Assess the burn of one body region. Replaces the assessments of that region in force. */
    public Entry burn(String device, long time, String loc, String pct, String depth) {
        return add(device, time, Entry.BURN, attrs("loc", loc, "pct", pct, "depth", depth, Entry.OVER, dots(burnHeads(loc))));
    }

    /**
     * Record a change made on a device without the plugin, seen as a difference between the event
     * received and this card. Two devices that see the same change record the same observation.
     */
    public Entry observe(String kind, long time, Map<String, String> attrs) {
        Entry e = new Entry(null, kind, time, attrs);
        ext.put(e.contentId(), e);
        return e;
    }

    public Entry observePosition(long time, double lat, double lon) { return observe(POS, time, attrs("lat", coord(lat), "lon", coord(lon))); }

    // ------------------------------------------------------------- derived view

    public boolean isVoided() { return voided().contains(WHOLE_CARD); }

    private Set<String> voided() {
        Set<String> out = new TreeSet<>();
        for (Entry e : entries.values()) if (Entry.VOID.equals(e.kind)) out.add(e.get("target"));
        return out;
    }

    /** Records of one kind that have not been voided, oldest first. */
    public List<Entry> live(String kind) {
        Set<String> voided = voided();
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries.values()) if (e.kind.equals(kind) && !voided.contains(e.dot.toString())) out.add(e);
        Collections.sort(out, Card::byTime);
        return out;
    }

    /** Every record that was voided, so a screen can show it struck through. */
    public List<Entry> voidedEntries() {
        Set<String> voided = voided();
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries.values()) if (voided.contains(e.dot.toString())) out.add(e);
        return out;
    }

    /** Of {@code group}, the records no other record of the group replaces. More than one means a conflict. */
    private static List<Entry> heads(List<Entry> group) {
        Set<String> replaced = new TreeSet<>();
        for (Entry e : group) for (String d : e.get(Entry.OVER).split(" ")) replaced.add(d);
        List<Entry> out = new ArrayList<>();
        for (Entry e : group) if (!replaced.contains(e.dot.toString())) out.add(e);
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

    /**
     * The status every device shows for this card. A person's assessment beats an automatic one
     * made without sight of it; among several the latest counts. With only automatic assessments
     * the one furthest along counts, so a card another request still lists stays requested.
     */
    public Tccc.Status status() {
        List<Entry> heads = heads(WHAT_STATUS);
        Entry best = null;
        for (Entry e : heads) if (!isAuto(e) && (best == null || byTime(e, best) > 0)) best = e;
        if (best == null) for (Entry e : heads) if (best == null || rank(statusOf(e)) > rank(statusOf(best))
                || (rank(statusOf(e)) == rank(statusOf(best)) && byTime(e, best) > 0)) best = e;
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

    /** True when people have to settle {@code what}: it has more than one assessment by a person in force. */
    public boolean conflict(String what) {
        int manual = 0;
        for (Entry e : heads(what)) if (!isAuto(e)) manual++;
        return manual > 1;
    }

    /** Every value a field holds; more than one means it was written concurrently. Latest first. */
    public List<FieldValue> fieldValues(String field) {
        List<FieldValue> out = new ArrayList<>(values(field).values());
        Collections.sort(out, (x, y) -> x.time != y.time ? Long.compare(y.time, x.time) : y.dot.compareTo(x.dot));
        return out;
    }

    /** The value every device shows for a field: the latest, then the greater dot. Empty when unset. */
    public String field(String field) {
        List<FieldValue> v = fieldValues(field);
        return v.isEmpty() ? "" : v.get(0).value;
    }

    /**
     * The position every device shows, as {@code lat,lon}; empty when unset. An observation from a
     * device without the plugin counts until a position written here replaces it.
     */
    public String position() {
        Set<String> replaced = new TreeSet<>();
        long bestTime = Long.MIN_VALUE; String bestKey = "", best = "";
        for (FieldValue v : values(POS).values()) {
            for (String id : v.over.split(" ")) replaced.add(id);
            if (v.time > bestTime || (v.time == bestTime && v.dot.toString().compareTo(bestKey) > 0)) {
                bestTime = v.time; bestKey = v.dot.toString(); best = v.value;
            }
        }
        for (Map.Entry<String, Entry> e : ext.entrySet()) {
            Entry o = e.getValue();
            if (!POS.equals(o.kind) || replaced.contains(e.getKey())) continue;
            if (o.time > bestTime || (o.time == bestTime && e.getKey().compareTo(bestKey) > 0)) {
                bestTime = o.time; bestKey = e.getKey(); best = o.get("lat") + "," + o.get("lon");
            }
        }
        return best;
    }

    public SortedMap<String, Long> versionVector() { return Collections.unmodifiableSortedMap(vv); }
    public List<Entry> observations() { return new ArrayList<>(ext.values()); }
    public int size() { return entries.size(); }

    // ------------------------------------------------------------------ helpers

    private static boolean isAuto(Entry e) { return "1".equals(e.get("auto")); }
    private static Tccc.Status statusOf(Entry e) { return en(Tccc.Status.class, e.get("v"), Tccc.Status.ACTIVE); }
    /** How far along a status is: on scene, evacuation requested, then every status that left the scene. */
    private static int rank(Tccc.Status s) { return s == Tccc.Status.ACTIVE ? 0 : s == Tccc.Status.EVAC_REQUESTED ? 1 : 2; }
    private static int byTime(Entry a, Entry b) { return a.time != b.time ? Long.compare(a.time, b.time) : a.dot.compareTo(b.dot); }
    private static <T extends Enum<T>> T en(Class<T> c, String s, T def) {
        try { return Enum.valueOf(c, s); } catch (IllegalArgumentException x) { return def; }
    }
    private static String dots(List<Entry> es) {
        if (es.isEmpty()) return null;
        Set<String> s = new TreeSet<>();
        for (Entry e : es) s.add(e.dot.toString());
        return String.join(" ", s);
    }
    static String coord(double v) { return String.format(Locale.US, "%.7f", v); }

    /** Builds an attribute map from name, value pairs; a null value leaves the attribute out. */
    public static Map<String, String> attrs(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) if (kv[i + 1] != null) m.put(kv[i], kv[i + 1]);
        return m;
    }

    /** The same text for the same card on every device. */
    public String canonical() {
        StringBuilder sb = new StringBuilder(uid).append('\n');
        for (Map.Entry<String, Long> e : vv.entrySet()) sb.append("vv ").append(e.getKey()).append(' ').append(e.getValue()).append('\n');
        for (Map.Entry<String, TreeMap<Dot, FieldValue>> f : fields.entrySet())
            for (FieldValue v : f.getValue().values()) sb.append("f ").append(f.getKey()).append(' ').append(v.canonical()).append('\n');
        for (Entry e : entries.values()) sb.append("e ").append(e.canonical()).append('\n');
        for (Map.Entry<String, Entry> e : ext.entrySet()) sb.append("x ").append(e.getKey()).append(' ').append(e.getValue().canonical()).append('\n');
        return sb.toString();
    }

    @Override public boolean equals(Object o) { return o instanceof Card && canonical().equals(((Card) o).canonical()); }
    @Override public int hashCode() { return canonical().hashCode(); }
    @Override public String toString() { return canonical(); }
}
