package io.github.vipersq.casualtykit.core;

import java.util.HashMap;
import java.util.Map;

/**
 * Puts a point of the app's body diagram ({@link BodyMap}) on the official DD Form 1380 figures.
 *
 * <p>The two drawings differ in shape, so the point is moved by body region: each app region has a
 * segment on the official figure, from one landmark to the next (shoulder to elbow, elbow to wrist,
 * hip to knee...), taken from the centres of the official fillable PDF's injury check boxes. A point
 * keeps its place along the region (top to bottom) and across it (outer edge to inner edge), so a
 * mark low on the app's forearm lands low on the official forearm, also where the official arm
 * slants. The front thighs run from just above the groin to the middle of the knee, as the app's
 * thigh starts at the hip and ends at the knee. Page points, Letter, origin top left.
 */
public final class Dd1380Figure {
    private Dd1380Figure() {}

    /** A segment on the official figure: from (x0, y0) to (x1, y1), half as wide as {@code half}. */
    static final class Seg {
        final float x0, y0, x1, y1, half;
        Seg(float x0, float y0, float x1, float y1, float half) { this.x0 = x0; this.y0 = y0; this.x1 = x1; this.y1 = y1; this.half = half; }
    }

    /** Official figure boxes (the images on the form), page points. */
    public static final float[] FRONT_BOX = { 112.8f, 218.6f, 224.4f, 445.4f }, BACK_BOX = { 287.9f, 218.6f, 399.5f, 445.4f };

    private static final Map<String, Seg> SEGS = new HashMap<>();

    private static void put(String name, float x0, float y0, float x1, float y1, float half) { SEGS.put(name, new Seg(x0, y0, x1, y1, half)); }

    static {
        // Front: the casualty's right is on the viewer's left, as in BodyMap.
        put("Head", 168f, 221f, 168f, 254f, 11.5f);
        put("Neck", 168f, 252f, 168f, 263f, 6.5f);
        put("Chest", 168f, 262f, 168f, 290f, 23f);
        put("Abdomen", 168f, 290f, 168f, 318f, 20f);
        put("Pelvis", 168f, 318f, 168f, 346f, 21f);
        put("R upper arm", 141.5f, 264f, 136.5f, 300.3f, 5.5f);
        put("R forearm", 136.0f, 300.3f, 127.7f, 330.3f, 6f);
        put("R hand", 127.7f, 330.3f, 125.0f, 351f, 6f);
        put("L upper arm", 194.5f, 264f, 199.5f, 300.3f, 5.5f);
        put("L forearm", 200.0f, 300.3f, 208.3f, 330.3f, 6f);
        put("L hand", 208.3f, 330.3f, 211.0f, 351f, 6f);
        put("R thigh", 154.2f, 340f, 155.6f, 386f, 10f);
        put("R lower leg", 155.6f, 386f, 159.0f, 426f, 6.5f);
        put("R foot", 159.0f, 426f, 160.5f, 443.5f, 5.5f);
        put("L thigh", 181.8f, 340f, 180.4f, 386f, 10f);
        put("L lower leg", 180.4f, 386f, 177.0f, 426f, 6.5f);
        put("L foot", 177.0f, 426f, 175.5f, 443.5f, 5.5f);
        // Back: the casualty's left is on the viewer's left.
        put("Head (back)", 342f, 221f, 342f, 249f, 11.5f);
        put("Neck (back)", 342f, 247f, 342f, 259f, 6.5f);
        put("Upper back", 342f, 259f, 342f, 295f, 23f);
        put("Lower back", 342f, 295f, 342f, 321f, 20f);
        put("Buttocks", 342f, 321f, 342f, 346f, 22f);
        put("L upper arm (back)", 318.5f, 265f, 313.0f, 299.1f, 5.5f);
        put("L forearm (back)", 312.5f, 299.1f, 302.4f, 327.4f, 6f);
        put("L hand (back)", 302.4f, 327.4f, 297.9f, 351f, 6f);
        put("R upper arm (back)", 365.5f, 265f, 371.3f, 299.9f, 5.5f);
        put("R forearm (back)", 371.8f, 299.9f, 382.0f, 329.7f, 6f);
        put("R hand (back)", 382.0f, 329.7f, 383.9f, 351f, 6f);
        put("L thigh (back)", 329.0f, 342f, 329.1f, 382.4f, 10f);
        put("L lower leg (back)", 329.1f, 382.4f, 333.1f, 431.5f, 6.5f);
        put("L foot (back)", 333.1f, 431.5f, 333.1f, 443.5f, 5.5f);
        put("R thigh (back)", 355.0f, 342f, 352.2f, 382.4f, 10f);
        put("R lower leg (back)", 352.2f, 382.4f, 348.9f, 431.5f, 6.5f);
        put("R foot (back)", 348.9f, 431.5f, 348.9f, 443.5f, 5.5f);
    }

    /**
     * The page point for a diagram point given as the card stores it (0..1 of the view box).
     * A point outside every region (it cannot be, as the app only takes taps on the body) falls
     * back to the figure box.
     */
    public static float[] place(String view, float nx, float ny) {
        boolean back = BodyMap.BACK.equals(view);
        float x = nx * BodyMap.WIDTH, y = ny * BodyMap.HEIGHT;
        BodyMap.Region r = BodyMap.regionAt(back ? BodyMap.BACK : BodyMap.FRONT, x, y);
        Seg s = r == null ? null : SEGS.get(r.name);
        if (s == null) {
            float[] b = back ? BACK_BOX : FRONT_BOX;
            return new float[] { b[0] + nx * (b[2] - b[0]), b[1] + ny * (b[3] - b[1]) };
        }
        // Along: where the point is between the region's top and bottom.
        float along = clamp((y - r.y0) / Math.max(1e-3f, r.y1 - r.y0));
        // Across: -1 at the region's left edge at this height, +1 at its right edge.
        float[] span = r.span(Math.max(r.y0 + 1e-3f, Math.min(r.y1 - 1e-3f, y)));
        float across = 0f;
        if (span != null && span[1] - span[0] > 1e-3f) across = Math.max(-1f, Math.min(1f, (x - (span[0] + span[1]) / 2f) / ((span[1] - span[0]) / 2f)));
        float dx = s.x1 - s.x0, dy = s.y1 - s.y0, len = (float) Math.sqrt(dx * dx + dy * dy);
        // Across the segment: +1 points to the viewer's right for a segment that runs down the page.
        float px = dy / len, py = -dx / len;
        return new float[] { s.x0 + along * dx + across * s.half * px, s.y0 + along * dy + across * s.half * py };
    }

    /** True when every region of both views has a segment; checked by a test. */
    static boolean complete() {
        for (String v : new String[] { BodyMap.FRONT, BodyMap.BACK })
            for (BodyMap.Region r : BodyMap.regions(v)) if (!SEGS.containsKey(r.name)) return false;
        return true;
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }
}
