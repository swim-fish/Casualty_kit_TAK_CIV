package io.github.vipersq.casualtykit.core.crdt;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * An immutable record on a card: a set of vitals, a treatment, a wound, a burn assessment, a note,
 * an assessment of status or precedence, or the voiding of another record. Records are only ever
 * added; a correction voids the old record and adds a new one.
 *
 * An observation taken from a device without the plugin has no dot. It is identified by a hash of
 * its content, so every device that sees the same change records the same observation.
 */
public final class Entry {
    public static final String VITALS = "vitals", TX = "tx", WOUND = "wound", BURN = "burn", NOTE = "note",
            ASSESS = "assess", VOID = "void", HANDOVER = "handover";
    /** A reference to a photo, by the hash of its file; the image is never on the card. */
    public static final String ATT = "att";
    /** A field value seen on a card from a version without dots. Attributes n (field) and v (value). */
    public static final String FIELD_SEEN = "fobs";
    /** Attribute listing the dots, separated by spaces, of the records this one replaces. */
    public static final String OVER = "over";
    /** On a handover: the uid of the receiving device, when the team was picked from the contacts. */
    public static final String TO_UID = "touid";
    /**
     * Reason of the void that withdraws a vitals or treatment record whose time was corrected. The
     * record with the corrected time names the withdrawn one in {@link #OVER}.
     */
    public static final String RETIME = "retime";
    /** Reason of the void that withdraws an attachment whose caption was changed; as {@link #RETIME}. */
    public static final String CAPTION = "caption";
    /** Reason of the void of a record the user removed. */
    public static final String REMOVED = "removed";

    /** Null for an observation from a device without the plugin. */
    public final Dot dot;
    public final String kind;
    public final long time;
    public final SortedMap<String, String> attrs;
    private transient String cachedId;

    public Entry(Dot dot, String kind, long time, Map<String, String> attrs) {
        this.dot = dot; this.kind = kind; this.time = time;
        TreeMap<String, String> m = new TreeMap<>();
        if (attrs != null) for (Map.Entry<String, String> e : attrs.entrySet())
            if (e.getValue() != null) m.put(e.getKey(), e.getValue());
        this.attrs = Collections.unmodifiableSortedMap(m);
    }

    public String get(String name) { String v = attrs.get(name); return v == null ? "" : v; }

    /** The same text for the same content on every device; the order of attributes does not matter. */
    public String canonical() {
        StringBuilder sb = new StringBuilder();
        sb.append(dot == null ? "-" : dot.toString()).append('|').append(kind).append('|').append(time);
        for (Map.Entry<String, String> e : attrs.entrySet())
            sb.append('|').append(e.getKey().length()).append(':').append(e.getKey())
              .append('=').append(e.getValue().length()).append(':').append(e.getValue());
        return sb.toString();
    }

    public String hash() { return sha256(canonical()); }

    /** Identifier of this content whatever its dot: the same on every device for the same content. */
    public String contentId() { return "x" + new Entry(null, kind, time, attrs).hash().substring(0, 16); }

    /** The key of this record on its card: its dot, or its content id when it has none. */
    public String id() {
        String id = cachedId;
        if (id == null) cachedId = id = dot == null ? contentId() : dot.toString();
        return id;
    }

    static String sha256(String s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    /** Two records that claim the same dot: keep the same one on every device. */
    static Entry pick(Entry a, Entry b) { return a.hash().compareTo(b.hash()) <= 0 ? a : b; }

    @Override public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Entry)) return false;
        Entry other = (Entry) o;
        return time == other.time && java.util.Objects.equals(dot, other.dot)
                && kind.equals(other.kind) && attrs.equals(other.attrs);
    }
    @Override public int hashCode() { return java.util.Objects.hash(dot, kind, time, attrs); }
    @Override public String toString() { return canonical(); }
}
