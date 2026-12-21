package io.github.vipersq.casualtykit.core.crdt;

/**
 * One value of a field such as blood type. A field normally holds one value; it holds several when
 * devices wrote it without having seen each other's value, until someone writes it again.
 */
public final class FieldValue {
    public final Dot dot;
    public final long time;
    public final String value;
    /** For the position: ids, separated by spaces, of the outside observations this value replaces. */
    public final String over;

    public FieldValue(Dot dot, long time, String value, String over) {
        this.dot = dot; this.time = time; this.value = value == null ? "" : value; this.over = over == null ? "" : over;
    }

    String canonical() { return dot + "|" + time + "|" + value.length() + ":" + value + "|" + over; }

    static FieldValue pick(FieldValue a, FieldValue b) {
        return Entry.sha256(a.canonical()).compareTo(Entry.sha256(b.canonical())) <= 0 ? a : b;
    }

    @Override public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof FieldValue)) return false;
        FieldValue other = (FieldValue) o;
        return time == other.time && java.util.Objects.equals(dot, other.dot)
                && value.equals(other.value) && over.equals(other.over);
    }
    @Override public int hashCode() { return java.util.Objects.hash(dot, time, value, over); }
    @Override public String toString() { return canonical(); }
}
