package io.github.vipersq.casualtykit.core.crdt;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

import io.github.vipersq.casualtykit.core.CotCodec;

/**
 * A fixed-size digest of the cards a device holds, sent so that other devices can find what it
 * missed (ADR 0002). Cards fall in {@link #n} buckets by uid; a bucket's hash covers the state of
 * every merged card in it. A device that receives a digest sends again its cards in the buckets
 * that differ from its own.
 */
public final class Digest {
    /** The CoT type of a digest event. It has no marker; devices without the plugin ignore it. */
    public static final String TYPE = "t-x-caskit-digest";
    public static final String DETAIL = "__casualtykit_digest";
    public static final int MIN_BUCKETS = 16, MAX_BUCKETS = 1024;
    /** About this many cards share a bucket before the bucket count doubles. */
    /** The catch-up choices a device can set, in minutes, and "off"; {@link #EVERY_DEFAULT} when unset. */
    public static final String EVERY_FAST = "5", EVERY_DEFAULT = "15", EVERY_SLOW = "60", EVERY_OFF = "off";
    public static final String[] EVERY = { EVERY_FAST, EVERY_DEFAULT, EVERY_SLOW, EVERY_OFF };

    /** Milliseconds between digests for a catch-up setting; 0 for off. An unknown value is the default. */
    public static long everyMs(String setting) {
        if (EVERY_OFF.equals(setting)) return 0;
        String m = EVERY_FAST.equals(setting) || EVERY_SLOW.equals(setting) ? setting : EVERY_DEFAULT;
        return Long.parseLong(m) * 60_000L;
    }

    static final int CARDS_PER_BUCKET = 8;

    /** The number of buckets, a power of two. */
    public final int n;
    /** One 16-bit hash per bucket. */
    final int[] h;

    private Digest(int n, int[] h) { this.n = n; this.h = h; }

    /** The bucket count for this many cards: a power of two from 16 to 1,024. */
    public static int bucketsFor(int cards) {
        int n = MIN_BUCKETS;
        while (n < MAX_BUCKETS && n * CARDS_PER_BUCKET < cards) n *= 2;
        return n;
    }

    /** The bucket of a uid among {@code n}. */
    public static int bucket(String uid, int n) { return (int) (hash32(uid) & 0xffffffffL) & (n - 1); }

    /** A hash of what a card holds: equal exactly when the cards are {@link Card#equals equal}. */
    public static int state(Card card) { return (int) hash32(card.uid + "\n" + card.canonical()); }

    /** The digest of cards given as uid and {@link #state}, over {@code n} buckets. */
    public static Digest of(Map<String, Integer> states, int n) {
        if (n < MIN_BUCKETS || n > MAX_BUCKETS || Integer.bitCount(n) != 1) throw new IllegalArgumentException("buckets " + n);
        int[] sum = new int[n];
        // A sum does not depend on the order the cards come in.
        for (Map.Entry<String, Integer> e : states.entrySet()) sum[bucket(e.getKey(), n)] += mix(e.getKey(), e.getValue());
        int[] h = new int[n];
        for (int i = 0; i < n; i++) h[i] = (sum[i] ^ (sum[i] >>> 16)) & 0xffff;
        return new Digest(n, h);
    }

    /** The buckets where {@code other}, of the same {@link #n}, differs from this. */
    public List<Integer> differing(Digest other) {
        if (other.n != n) throw new IllegalArgumentException("buckets " + other.n + " and " + n);
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < n; i++) if (h[i] != other.h[i]) out.add(i);
        return out;
    }

    /** The bucket hashes, 4 hex digits each. */
    public String hex() {
        StringBuilder sb = new StringBuilder(n * 4);
        for (int v : h) sb.append(String.format(Locale.ROOT, "%04x", v));
        return sb.toString();
    }

    /** A digest from its bucket count and {@link #hex}; null when they do not fit. */
    public static Digest fromHex(int n, String hex) {
        if (n < MIN_BUCKETS || n > MAX_BUCKETS || Integer.bitCount(n) != 1 || hex == null || hex.length() != n * 4) return null;
        int[] h = new int[n];
        try {
            for (int i = 0; i < n; i++) h[i] = Integer.parseInt(hex.substring(i * 4, i * 4 + 4), 16);
        } catch (NumberFormatException e) {
            return null;
        }
        return new Digest(n, h);
    }

    /**
     * The digest as a CoT event from {@code device}. The point is the "unknown" point of CoT; the
     * event is never put on the map.
     */
    public String toCot(String device, long now, long staleMs) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<event version=\"2.0\" uid=\"" + uidFor(device) + "\" type=\"" + TYPE + "\" how=\"m-g\""
                + " time=\"" + iso(now) + "\" start=\"" + iso(now) + "\" stale=\"" + iso(now + staleMs) + "\">"
                + "<point lat=\"0\" lon=\"0\" hae=\"9999999\" ce=\"9999999\" le=\"9999999\"/>"
                + "<detail><" + DETAIL + " v=\"1\" n=\"" + n + "\" h=\"" + hex() + "\"/></detail></event>";
    }

    /** The uid of a device's digest events. */
    public static String uidFor(String device) { return "CASKIT-DIGEST-" + device.replaceAll("[^A-Za-z0-9._-]", "_"); }

    /** The digest an event carries, or null. */
    public static Digest fromCot(String xml) {
        try {
            Element ev = CotCodec.parseXml(xml);
            if (!TYPE.equals(ev.getAttribute("type"))) return null;
            Node d = ev.getElementsByTagName(DETAIL).item(0);
            if (!(d instanceof Element)) return null;
            Element e = (Element) d;
            if (!"1".equals(e.getAttribute("v"))) return null;
            return fromHex(Integer.parseInt(e.getAttribute("n")), e.getAttribute("h"));
        } catch (Exception e) {
            return null;
        }
    }

    private static int mix(String uid, int state) { return (int) hash32(uid + "#" + state); }

    private static long hash32(String s) {
        try {
            byte[] b = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return ((b[0] & 0xffL) << 24) | ((b[1] & 0xffL) << 16) | ((b[2] & 0xffL) << 8) | (b[3] & 0xffL);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String iso(long t) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(t));
    }
}
