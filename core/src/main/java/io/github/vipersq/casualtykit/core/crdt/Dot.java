package io.github.vipersq.casualtykit.core.crdt;

/**
 * One edit on one card: the device that made it and that device's counter for the card. Unique
 * within a card as long as a device never reuses a counter.
 */
public final class Dot implements Comparable<Dot> {
    public final String device;
    public final long n;

    public Dot(String device, long n) {
        if (device == null || device.isEmpty() || device.indexOf(':') >= 0 || device.indexOf(' ') >= 0 || n < 1)
            throw new IllegalArgumentException("bad dot " + device + ":" + n);
        this.device = device; this.n = n;
    }

    /** Parses {@code device:counter}; null when the text is not a dot. */
    public static Dot parse(String s) {
        if (s == null) return null;
        int i = s.lastIndexOf(':');
        if (i <= 0) return null;
        try { return new Dot(s.substring(0, i), Long.parseLong(s.substring(i + 1))); }
        catch (IllegalArgumentException e) { return null; }
    }

    @Override public int compareTo(Dot o) {
        int c = device.compareTo(o.device);
        return c != 0 ? c : Long.compare(n, o.n);
    }
    @Override public boolean equals(Object o) { return o instanceof Dot && compareTo((Dot) o) == 0; }
    @Override public int hashCode() { return device.hashCode() * 31 + (int) (n ^ (n >>> 32)); }
    @Override public String toString() { return device + ":" + n; }
}
