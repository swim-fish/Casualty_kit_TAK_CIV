package io.github.vipersq.casualtykit.core;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * What became of the photos of one package on the device that received it, sent back to the device
 * they came from, and to it only. ATAK's own acknowledgement says no more than that the file was
 * fetched. It names no card and changes none.
 */
public final class PhotoReceipt {
    /** The CoT type. It has no marker; devices without the plugin, and 0.7, ignore it and are not sent one. */
    public static final String TYPE = "t-x-caskit-photos";
    public static final String DETAIL = "__casualtykit_photos";
    /** The most photos a package is looked at for, and so the most a receipt can speak of. */
    public static final int MAX_PHOTOS = 50;
    /** Longest event read, with what a server adds, and longest device uid. */
    private static final int MAX_EVENT = 16_384, MAX_DEVICE = 128;

    /** The id of the package, and the uid of the device that received it. */
    public final String packageId, from;
    /** On a card or draft there; and kept until its card comes. */
    public final int kept, waiting;
    /** Not kept: no room under the limit on photos, too little free space, too many that wait for a card, and not usable. */
    public final int full, noSpace, tooMany, unusable;

    public PhotoReceipt(String packageId, String from, int kept, int waiting, int full, int noSpace, int tooMany, int unusable) {
        this.packageId = packageId; this.from = from; this.kept = kept; this.waiting = waiting;
        this.full = full; this.noSpace = noSpace; this.tooMany = tooMany; this.unusable = unusable;
    }

    /** All photos it speaks of. */
    public int total() { return kept + waiting + full + noSpace + tooMany + unusable; }

    /** Whether {@code id} can be a package's: a UUID as Java writes it. */
    public static boolean isPackageId(String id) { return id != null && id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"); }

    public static boolean isDevice(String uid) {
        if (uid == null || uid.isEmpty() || uid.length() > MAX_DEVICE) return false;
        for (int i = 0; i < uid.length(); i++) if (uid.charAt(i) < ' ' || uid.charAt(i) > '~') return false;
        return true;
    }

    public String toCot(long now, long staleMs) throws Exception {
        if (!isPackageId(packageId) || !isDevice(from) || total() > MAX_PHOTOS) throw new IllegalArgumentException("no receipt");
        Document d = CotCodec.newDocument();
        Element ev = d.createElement("event"), point = d.createElement("point"), detail = d.createElement("detail"), r = d.createElement(DETAIL);
        d.appendChild(ev);
        ev.setAttribute("version", "2.0");
        ev.setAttribute("uid", "CASKIT-PHOTOS-" + packageId + "-" + from.replaceAll("[^A-Za-z0-9._-]", "_"));
        ev.setAttribute("type", TYPE);
        ev.setAttribute("how", "m-g");
        ev.setAttribute("time", iso(now));
        ev.setAttribute("start", iso(now));
        ev.setAttribute("stale", iso(now + staleMs));
        point.setAttribute("lat", "0"); point.setAttribute("lon", "0");
        for (String a : new String[] { "hae", "ce", "le" }) point.setAttribute(a, "9999999");
        r.setAttribute("v", "1");
        r.setAttribute("package", packageId);
        r.setAttribute("from", from);
        int[] n = { kept, waiting, full, noSpace, tooMany, unusable };
        for (int i = 0; i < n.length; i++) r.setAttribute(COUNTS[i], String.valueOf(n[i]));
        detail.appendChild(r);
        ev.appendChild(point);
        ev.appendChild(detail);
        return CotCodec.writeXml(d);
    }

    private static final String[] COUNTS = { "kept", "waiting", "full", "nospace", "toomany", "unusable" };

    /** The receipt an event carries, or null when it is none, or anything about it is not as written above. Anyone can send one. */
    public static PhotoReceipt fromCot(String xml) {
        if (xml == null || xml.length() > MAX_EVENT) return null;
        try {
            Element ev = CotCodec.parseXml(xml);
            if (!TYPE.equals(ev.getAttribute("type"))) return null;
            Element r = null;
            for (Node d = ev.getFirstChild(); d != null; d = d.getNextSibling())
                if ("detail".equals(d.getNodeName())) for (Node e = d.getFirstChild(); e != null; e = e.getNextSibling())
                    if (DETAIL.equals(e.getNodeName())) { if (r != null) return null; r = (Element) e; }
            if (r == null || !"1".equals(r.getAttribute("v")) || !isPackageId(r.getAttribute("package")) || !isDevice(r.getAttribute("from"))) return null;
            int[] n = new int[COUNTS.length];
            for (int i = 0; i < n.length; i++) {
                String v = r.getAttribute(COUNTS[i]);
                if (!v.matches("[0-9]{1,2}")) return null;
                n[i] = Integer.parseInt(v);
            }
            PhotoReceipt out = new PhotoReceipt(r.getAttribute("package"), r.getAttribute("from"), n[0], n[1], n[2], n[3], n[4], n[5]);
            return out.total() > MAX_PHOTOS ? null : out;
        } catch (Exception e) {
            return null;
        }
    }

    private static String iso(long t) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(t));
    }
}
