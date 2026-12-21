package io.github.vipersq.casualtykit.core;

/**
 * How much of a body-map region a burn's shading covers. A burn on part of a region (half or a
 * quarter of it) is shaded as a level band across the region whose area is that share of the
 * region's area, so a quarter of the chest looks like a quarter. The band is centred on the
 * burn's own height on the diagram, where its label is, and moved to stay inside the region.
 */
public final class BurnShade {
    private BurnShade() { }

    /** A share at least this close to 1 shades the whole region. */
    private static final double WHOLE = 0.995;

    /**
     * The band {top, bottom} in view units that a burn covering {@code share} of {@code region}
     * shades, centred on {@code y} (view units); null when the whole region is shaded.
     */
    public static float[] band(BodyMap.Region region, double share, float y) {
        if (Double.isNaN(share) || share >= WHOLE) return null;
        double top = region.y0, bottom = region.y1;
        double c = Math.max(top, Math.min(bottom, y));
        if (share <= 0) return new float[] { (float) c, (float) c };
        double want = area(region.outline, top, bottom) * share;
        // The band's area only grows with its height, so halving finds the height for the share.
        double lo = 0, hi = bottom - top;
        for (int i = 0; i < 40; i++) {
            double h = (lo + hi) / 2;
            double[] w = window(c, h, top, bottom);
            if (area(region.outline, w[0], w[1]) < want) lo = h; else hi = h;
        }
        double[] w = window(c, hi, top, bottom);
        return new float[] { (float) w[0], (float) w[1] };
    }

    /** {c - h, c + h}, moved to stay inside top..bottom. */
    private static double[] window(double c, double h, double top, double bottom) {
        double a = c - h, b = c + h;
        if (a < top) { b += top - a; a = top; }
        if (b > bottom) { a -= b - bottom; b = bottom; }
        return new double[] { Math.max(a, top), b };
    }

    /** Area of the closed outline x0,y0,x1,y1,... between the heights top and bottom. */
    static double area(float[] outline, double top, double bottom) {
        double[] p = new double[outline.length];
        for (int i = 0; i < p.length; i++) p[i] = outline[i];
        p = clip(clip(p, top, true), bottom, false);
        double a = 0;
        int n = p.length / 2;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            a += p[2 * i] * p[2 * j + 1] - p[2 * j] * p[2 * i + 1];
        }
        return Math.abs(a) / 2;
    }

    /** The outline cut at height {@code lim}, keeping what is below it ({@code keepBelow}) or above it. */
    private static double[] clip(double[] p, double lim, boolean keepBelow) {
        int n = p.length / 2;
        if (n == 0) return p;
        double[] out = new double[4 * n + 4];
        int m = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double ax = p[2 * i], ay = p[2 * i + 1], bx = p[2 * j], by = p[2 * j + 1];
            boolean aIn = keepBelow ? ay >= lim : ay <= lim, bIn = keepBelow ? by >= lim : by <= lim;
            if (aIn) { out[m++] = ax; out[m++] = ay; }
            if (aIn != bIn) {
                double t = (lim - ay) / (by - ay);
                out[m++] = ax + t * (bx - ax);
                out[m++] = lim;
            }
        }
        double[] r = new double[m];
        System.arraycopy(out, 0, r, 0, m);
        return r;
    }
}
