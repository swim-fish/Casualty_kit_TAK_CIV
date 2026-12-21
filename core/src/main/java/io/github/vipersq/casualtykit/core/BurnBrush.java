package io.github.vipersq.casualtykit.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Marking burns on the body diagram with a depth brush, one tap per region or per limb, instead of
 * one dialog per region. See {@code docs/plans/burn-brush.md}.
 *
 * Rules: a tap on a region not burned marks it whole at the brush depth; a tap with the depth it
 * already has steps its area whole, 1/2, 1/4, then removes it; a more severe brush raises its depth
 * and keeps its area; a less severe one changes nothing, so a brush never lowers a depth and the
 * order of marking does not matter. With {@link Scope#LIMB} a tap on an arm or a leg applies the
 * result for the tapped part to the upper arm, forearm and hand (or thigh, lower leg and foot) of
 * that side in that view, leaving any part more severe than the brush as it is. Head, neck and
 * trunk regions are always one region. Each region keeps one burn and one depth, as
 * {@link Burns#find} expects, so the sync format does not change.
 */
public final class BurnBrush {
    private BurnBrush() {}

    public enum Scope { REGION, LIMB }

    /** A depth to mark with (null for a depth not recorded), or the eraser. */
    public static final class Brush {
        public final Tccc.BurnDepth depth;
        public final boolean erase;
        private Brush(Tccc.BurnDepth depth, boolean erase) { this.depth = depth; this.erase = erase; }
        public static final Brush ERASE = new Brush(null, true);
        public static Brush of(Tccc.BurnDepth depth) { return new Brush(depth, false); }
        @Override public boolean equals(Object o) {
            return o instanceof Brush && ((Brush) o).erase == erase && ((Brush) o).depth == depth;
        }
        @Override public int hashCode() { return (erase ? 7 : 0) + (depth == null ? 1 : depth.ordinal() + 2); }
    }

    /** One region a tap changed: its burn after the tap, or null when the burn was removed. */
    public static final class Change {
        public final String region;
        public final Injury burn;
        Change(String region, Injury burn) { this.region = region; this.burn = burn; }
    }

    /** What a tap did, for the line under the diagram. */
    public static final class Result {
        /** Regions changed, the tapped one first. */
        public final List<Change> changes;
        /** When the tapped region was left as it was because it is more severe than the brush: its burn. */
        public final Injury kept;
        Result(List<Change> changes, Injury kept) { this.changes = Collections.unmodifiableList(changes); this.kept = kept; }
        public boolean changed() { return !changes.isEmpty(); }
    }

    /** Areas a repeated tap steps through, as shares of the region. */
    private static final double[] STEPS = { 1, 0.5, 0.25 };
    /** Stored areas are rounded to two decimals; a step this close to the area counts as the area. */
    private static final double EPS = 0.01;

    private static final String[] ARM = { "upper arm", "forearm", "hand" };
    private static final String[] LEG = { "thigh", "lower leg", "foot" };

    /** Order of severity: not recorded, superficial, partial, full thickness. */
    public static int severity(Tccc.BurnDepth d) { return d == null ? 0 : d.ordinal() + 1; }

    /**
     * Apply one tap to {@code c.injuries}.
     *
     * @param view   {@link BodyMap#FRONT} or {@link BodyMap#BACK}
     * @param tapped the region tapped in that view
     * @param nx     the tap, normalised 0..1 within the view, kept on a burn the tap creates there
     */
    public static Result tap(Casualty c, String view, BodyMap.Region tapped, float nx, float ny, Brush brush, Scope scope) {
        List<BodyMap.Region> parts = scope == Scope.LIMB ? limb(view, tapped) : null;
        if (parts == null) parts = Collections.singletonList(tapped);
        List<Change> changes = new ArrayList<>();
        if (brush.erase) {
            for (BodyMap.Region p : parts) {
                Injury ex = Burns.find(c, p.name);
                if (ex == null) continue;
                c.injuries.remove(ex);
                changes.add(new Change(p.name, null));
            }
            return new Result(changes, null);
        }
        // The tapped region decides the share and depth; every part of a limb then takes them.
        Injury here = Burns.find(c, tapped.name);
        double share;
        if (here == null) {
            share = 1;
        } else if (severity(here.burnDepth) > severity(brush.depth)) {
            return new Result(changes, here);
        } else if (here.burnDepth == brush.depth) {
            share = next(here, tapped.name);
        } else {
            share = shareOf(here, tapped.name);
        }
        for (BodyMap.Region p : parts) {
            Injury ex = Burns.find(c, p.name);
            if (ex != null && severity(ex.burnDepth) > severity(brush.depth)) continue;
            if (share <= 0) {
                if (ex == null) continue;
                c.injuries.remove(ex);
                changes.add(new Change(p.name, null));
                continue;
            }
            double max = Burns.regionMax(p.name);
            double pct = Double.isNaN(max) ? -1 : Burns.clamp(p.name, max * share);
            if (ex != null && ex.burnDepth == brush.depth && same(ex.burnPct, pct)) continue;
            if (ex == null) {
                float[] at = p == tapped ? new float[] { nx, ny } : normalised(p.centre());
                ex = new Injury(p.name, Burns.TYPE).at(view, at[0], at[1]);
                c.injuries.add(ex);
            }
            ex.burnPct = pct;
            ex.burnDepth = brush.depth;
            Change ch = new Change(p.name, ex);
            if (p == tapped) changes.add(0, ch); else changes.add(ch);
        }
        return new Result(changes, null);
    }

    /** The next share after the burn's area: the largest step below it, or 0 to remove it. */
    static double next(Injury burn, String region) {
        double max = Burns.regionMax(region);
        if (Double.isNaN(max) || max <= 0) return 0;
        double area = burn.burnPct < 0 ? max : burn.burnPct;
        for (double s : STEPS) if (max * s < area - EPS) return s;
        return 0;
    }

    /** The burn's area as a share of its region; a burn with no area counts as whole. */
    public static double shareOf(Injury burn, String region) {
        double max = Burns.regionMax(region);
        if (Double.isNaN(max) || max <= 0 || burn.burnPct < 0) return 1;
        return Math.min(1, burn.burnPct / max);
    }

    /**
     * The three parts of the arm or leg the region belongs to, on the same side and in the same
     * view; null for a region that is not part of a limb.
     */
    public static List<BodyMap.Region> limb(String view, BodyMap.Region region) {
        String n = region.name;
        String sfx = n.endsWith(" (back)") ? " (back)" : "";
        String base = n.substring(0, n.length() - sfx.length());
        if (base.length() < 3 || (!base.startsWith("R ") && !base.startsWith("L "))) return null;
        String side = base.substring(0, 2), part = base.substring(2);
        String[] group = contains(ARM, part) ? ARM : contains(LEG, part) ? LEG : null;
        if (group == null) return null;
        List<BodyMap.Region> out = new ArrayList<>();
        out.add(region);
        for (String g : group) {
            if (g.equals(part)) continue;
            BodyMap.Region r = find(view, side + g + sfx);
            if (r != null) out.add(r);
        }
        return out;
    }

    private static BodyMap.Region find(String view, String name) {
        for (BodyMap.Region r : BodyMap.regions(view)) if (r.name.equals(name)) return r;
        return null;
    }

    private static boolean contains(String[] a, String s) {
        for (String x : a) if (x.equals(s)) return true;
        return false;
    }

    private static boolean same(double a, double b) { return Math.abs(a - b) < 1e-9; }

    private static float[] normalised(float[] unit) {
        return new float[] { unit[0] / BodyMap.WIDTH, unit[1] / BodyMap.HEIGHT };
    }
}
