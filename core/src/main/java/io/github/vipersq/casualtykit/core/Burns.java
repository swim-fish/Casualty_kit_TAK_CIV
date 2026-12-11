package io.github.vipersq.casualtykit.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Map;

/**
 * Burned body surface area (TBSA) from burns marked on the body diagram, with adult Lund and Browder
 * percentages for each diagram region.
 *
 * Values follow the adult column of the Lund and Browder chart as printed in Hettiaratchy and Papini,
 * BMJ 2004;329:101, figure 2: head 7, neck 2, anterior and posterior trunk 13 each, buttocks 2.5 each,
 * genitalia 1, upper arm 4, forearm 3, thigh 9.5, lower leg 7, foot 3.5, each split evenly between
 * front and back. That figure marks each hand 1.5 front and back (3 per hand), which makes the chart
 * add up to 101; the common tabular form gives 2.5 per hand, used here so the regions add up to 100.
 * The chart does not split the trunk; chest/abdomen and upper/lower back take 7 and 6 of its 13.
 * Children's heads and legs differ, so these values are for adults only.
 */
public final class Burns {
    private Burns() {}

    /** Injury type used for burns, as offered on the body diagram. */
    public static final String TYPE = "Burn";

    private static final Map<String, Double> ADULT = new HashMap<>();
    static {
        ADULT.put("Head", 3.5); ADULT.put("Neck", 1.0);
        ADULT.put("Chest", 7.0); ADULT.put("Abdomen", 6.0); ADULT.put("Pelvis", 1.0);
        ADULT.put("Upper back", 7.0); ADULT.put("Lower back", 6.0); ADULT.put("Buttocks", 5.0);
        ADULT.put("upper arm", 2.0); ADULT.put("forearm", 1.5); ADULT.put("hand", 1.25);
        ADULT.put("thigh", 4.75); ADULT.put("lower leg", 3.5); ADULT.put("foot", 1.75);
    }

    /** Adult share of the whole body for a diagram region, in percent; NaN for a name not on the diagram. */
    public static double regionMax(String region) {
        if (region == null) return Double.NaN;
        String n = region.trim();
        if (n.endsWith(" (back)")) n = n.substring(0, n.length() - 7);
        if (n.startsWith("R ") || n.startsWith("L ")) n = n.substring(2);
        Double v = ADULT.get(n);
        return v == null ? Double.NaN : v;
    }

    /** Clamp a burn to 0..100 and to its region's share when the region is known. */
    public static double clamp(String region, double pct) {
        double max = regionMax(region);
        double hi = Double.isNaN(max) ? 100 : max;
        return Math.max(0, Math.min(hi, pct));
    }

    /** The burn already recorded for a region, or null. One burn per region keeps the total within the chart. */
    public static Injury find(Casualty c, String region) {
        for (Injury i : c.injuries) if (i.isBurn() && i.location.equals(region)) return i;
        return null;
    }

    public static final class Total {
        /** Partial, full and not-assessed depth; superficial burns are kept apart and not counted. */
        public double partial, full, unassessed, superficial;
        /** Directly entered burned area, or negative. */
        public double estimate = -1;
        /** Sum of the counted burns, at most 100. */
        public double sum() { return Math.min(100, partial + full + unassessed); }
        /** The figure to report: the direct entry when given, otherwise the sum. */
        public double tbsa() { return estimate >= 0 ? estimate : sum(); }
        public boolean isEstimate() { return estimate >= 0; }
        public boolean any() { return estimate >= 0 || partial + full + unassessed + superficial > 0; }
    }

    public static Total of(Casualty c) {
        Total t = new Total();
        for (Injury i : c.injuries) {
            if (!i.isBurn() || i.burnPct <= 0) continue;
            if (i.burnDepth == null) t.unassessed += i.burnPct;
            else if (i.burnDepth == Tccc.BurnDepth.SUPERFICIAL) t.superficial += i.burnPct;
            else if (i.burnDepth == Tccc.BurnDepth.PARTIAL) t.partial += i.burnPct;
            else t.full += i.burnPct;
        }
        if (c.tbsaEstimate >= 0) t.estimate = Math.min(100, c.tbsaEstimate);
        return t;
    }

    /** One-line summary for MIST and ZMIST, e.g. "Burns 23% TBSA adult (PT 15, FT 8)"; empty when there is none. */
    public static String summary(Casualty c) {
        Total t = of(c);
        if (!t.any()) return "";
        StringBuilder sb = new StringBuilder("Burns ").append(fmt(t.tbsa())).append("% TBSA adult");
        if (t.isEstimate()) sb.append(" est");
        StringBuilder parts = new StringBuilder();
        part(parts, "PT", t.partial); part(parts, "FT", t.full); part(parts, "depth UNK", t.unassessed);
        if (parts.length() > 0) sb.append(" (").append(parts).append(')');
        return sb.toString();
    }

    private static void part(StringBuilder sb, String label, double v) {
        if (v <= 0) return;
        if (sb.length() > 0) sb.append(", ");
        sb.append(label).append(' ').append(fmt(v));
    }

    /** Up to two decimals, no trailing zeros, always with a dot: 4.75, 9.5, 23. */
    public static String fmt(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
}
