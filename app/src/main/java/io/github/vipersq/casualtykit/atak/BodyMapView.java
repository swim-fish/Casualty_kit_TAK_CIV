package io.github.vipersq.casualtykit.atak;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.List;

import io.github.vipersq.casualtykit.core.BodyMap;
import io.github.vipersq.casualtykit.core.BurnBrush;
import io.github.vipersq.casualtykit.core.BurnShade;
import io.github.vipersq.casualtykit.core.Burns;
import io.github.vipersq.casualtykit.core.Injury;
import io.github.vipersq.casualtykit.core.Treatment;

/**
 * Front and back body diagrams side by side. Tapping a body region reports the region and the exact
 * spot; injuries already placed are drawn as numbered markers matching the list under the diagram.
 * Tourniquets are drawn as amber bands across the limb, on both views, from the site on the treatment.
 * With a long-press listener set, holding a region reports it there instead of as a tap.
 */
class BodyMapView extends View {
    interface Listener { void onTap(String view, BodyMap.Region region, float nx, float ny); }

    /** Layout in diagram units: two views with a gap between them and a caption strip above. */
    private static final float GAP = 20f, CAPTION = 16f;
    private static final float TOTAL_W = BodyMap.WIDTH * 2 + GAP, TOTAL_H = BodyMap.HEIGHT + CAPTION;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
            text = new Paint(Paint.ANTI_ALIAS_FLAG), marker = new Paint(Paint.ANTI_ALIAS_FLAG),
            markerRing = new Paint(Paint.ANTI_ALIAS_FLAG), markerText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint guide = new Paint(Paint.ANTI_ALIAS_FLAG), guideFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tqBand = new Paint(Paint.ANTI_ALIAS_FLAG), tqEdge = new Paint(Paint.ANTI_ALIAS_FLAG),
            tqText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pill = new RectF();
    private Path[] frontPaths, backPaths;
    private final float density;
    private final int touchSlop;
    private List<Injury> injuries = new ArrayList<>();
    private List<Treatment> treatments = new ArrayList<>();
    private Listener listener;
    /** Told about a region held down; null to treat a long press as a tap. */
    private Listener longPress;
    /** The press under way was reported as a long press, so lifting the finger is not a tap. */
    private boolean longFired;
    private final Runnable longPressRun = this::fireLongPress;
    /** Burn view: only burns are marked, each with its share of the body instead of a number. */
    private boolean burnMode;
    private String pressedView;
    private BodyMap.Region pressedRegion;
    private float downX, downY;

    /** Captions drawn on the canvas: front, back, patient's right, patient's left. */
    private String front = BodyMap.FRONT, back = BodyMap.BACK, right = "R", left = "L";

    void setLabels(String front, String back, String right, String left) {
        this.front = front; this.back = back; this.right = right; this.left = left;
        invalidate();
    }

    BodyMapView(Context ctx) {
        super(ctx);
        density = ctx.getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setColor(Style.BODY_STROKE);
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeCap(Paint.Cap.ROUND);
        guide.setColor(Style.BODY_STROKE);
        guideFill.setColor(Style.BODY_STROKE);
        text.setColor(Style.MUTED);
        text.setTextAlign(Paint.Align.CENTER);
        marker.setColor(Style.RED);
        markerRing.setStyle(Paint.Style.STROKE);
        markerRing.setStrokeWidth(2f * density);
        markerRing.setColor(0xFFFFFFFF);
        markerText.setColor(0xFFFFFFFF);
        markerText.setTextAlign(Paint.Align.CENTER);
        markerText.setTypeface(Typeface.DEFAULT_BOLD);
        pillFill.setColor(0xE0202630);
        tqBand.setStyle(Paint.Style.STROKE);
        tqBand.setStrokeCap(Paint.Cap.BUTT);
        tqBand.setColor(Style.AMBER);
        tqEdge.setStyle(Paint.Style.STROKE);
        tqEdge.setStrokeCap(Paint.Cap.BUTT);
        tqEdge.setColor(0xFF202630);
        tqText.setColor(Style.AMBER);
        tqText.setTypeface(Typeface.DEFAULT_BOLD);
    }

    void setListener(Listener l) { listener = l; }

    void setLongPressListener(Listener l) { longPress = l; }

    /** The list is kept by reference; call {@link #invalidate()} after changing it. */
    void setInjuries(List<Injury> list) { injuries = list; invalidate(); }

    void setBurnMode(boolean on) { burnMode = on; invalidate(); }

    /** The list is kept by reference; call {@link #invalidate()} after changing it. */
    void setTreatments(List<Treatment> list) { treatments = list; invalidate(); }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        if (w <= 0) w = (int) (320 * density);
        // Cap the height so the diagram never fills more than a comfortable part of the pane.
        int h = (int) Math.min(w * TOTAL_H / TOTAL_W, 420 * density);
        setMeasuredDimension(w, h);
    }

    private float scale() { return Math.min(getWidth() / TOTAL_W, getHeight() / TOTAL_H); }
    private float originX(int viewIndex) { return (getWidth() - TOTAL_W * scale()) / 2f + viewIndex * (BodyMap.WIDTH + GAP) * scale(); }
    private float originY() { return CAPTION * scale(); }

    /** Region outlines as paths in diagram units, built once per view. */
    private Path[] pathsFor(String view) {
        boolean back = BodyMap.BACK.equals(view);
        if (back ? backPaths != null : frontPaths != null) return back ? backPaths : frontPaths;
        List<BodyMap.Region> regions = BodyMap.regions(view);
        Path[] out = new Path[regions.size()];
        for (int i = 0; i < out.length; i++) {
            float[] o = regions.get(i).outline;
            Path p = new Path();
            p.moveTo(o[0], o[1]);
            for (int k = 2; k < o.length; k += 2) p.lineTo(o[k], o[k + 1]);
            p.close();
            out[i] = p;
        }
        if (back) backPaths = out; else frontPaths = out;
        return out;
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = scale();
        if (s <= 0) return;
        text.setTextSize(Math.max(9 * density, 7.5f * s));
        // Stroke widths are given in diagram units because the body is drawn on a scaled canvas.
        stroke.setStrokeWidth(1.3f * density / s);
        guide.setStrokeWidth(0.9f * density / s);
        for (int k = 0; k < 2; k++) {
            String view = k == 0 ? BodyMap.FRONT : BodyMap.BACK;
            float ox = originX(k), oy = originY();
            text.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText(k == 0 ? front : back, ox + BodyMap.WIDTH * s / 2, CAPTION * s * 0.75f, text);
            // Which side of the casualty is on the viewer's left in this view.
            c.drawText(k == 0 ? right : left, ox + 8 * s, oy + 32 * s, text);
            c.drawText(k == 0 ? left : right, ox + 92 * s, oy + 32 * s, text);
            // Translated side names also get R / L underneath, the letters used on the card and in CoT.
            if (!"R".equals(right) || !"L".equals(left)) {
                float dy = text.getTextSize() * 1.15f;
                c.drawText(k == 0 ? "R" : "L", ox + 8 * s, oy + 32 * s + dy, text);
                c.drawText(k == 0 ? "L" : "R", ox + 92 * s, oy + 32 * s + dy, text);
            }

            List<BodyMap.Region> regions = BodyMap.regions(view);
            Path[] paths = pathsFor(view);
            c.save();
            c.translate(ox, oy);
            c.scale(s, s);
            for (int i = 0; i < paths.length; i++) {
                // Regions are shaded only in the burn view; the injury view marks tapped spots as before.
                BodyMap.Region rg = regions.get(i);
                Injury burn = burnMode ? burnOn(rg.name) : null;
                boolean pressed = rg == pressedRegion && view.equals(pressedView);
                // A burn on half or a quarter of a region shades a band of that share of it, at the burn.
                float[] band = burn == null || pressed ? null
                        : BurnShade.band(rg, BurnBrush.shareOf(burn, rg.name), burn.y * BodyMap.HEIGHT);
                fill.setColor(pressed ? Style.BODY_PRESSED : burn != null && band == null ? burnColour(burn) : Style.BODY);
                c.drawPath(paths[i], fill);
                if (band != null) {
                    c.save();
                    c.clipRect(rg.x0 - 1, band[0], rg.x1 + 1, band[1]);
                    fill.setColor(burnColour(burn));
                    c.drawPath(paths[i], fill);
                    c.restore();
                }
                c.drawPath(paths[i], stroke);
            }
            // Light anatomical guides so front and back are told apart at a glance.
            if (k == 0) {
                c.drawLine(50, 40, 50, 66, guide);
                c.drawCircle(50, 86.8f, 0.8f, guideFill);
            } else {
                c.drawLine(50, 36, 50, 108, guide);
            }
            c.restore();
        }
        if (!burnMode) drawTourniquets(c, s);
        float rad = Math.max(9 * density, 4.2f * s);
        markerText.setTextSize(rad * 1.15f);
        for (int i = 0; i < injuries.size(); i++) {
            Injury in = injuries.get(i);
            if (!in.onDiagram() || burnMode && !in.isBurn()) continue;
            float cx = originX(BodyMap.BACK.equals(in.view) ? 1 : 0) + in.x * BodyMap.WIDTH * s;
            float cy = originY() + in.y * BodyMap.HEIGHT * s;
            if (burnMode) { drawPill(c, cx, cy, rad, in.burnPct >= 0 ? Burns.fmt(in.burnPct) + "%" : "?"); continue; }
            c.drawCircle(cx, cy, rad, marker);
            c.drawCircle(cx, cy, rad, markerRing);
            c.drawText(String.valueOf(i + 1), cx, cy + rad * 0.4f, markerText);
        }
    }

    /** Amber bands across the limb for each tourniquet, labelled "TQ" on the outer side. */
    private void drawTourniquets(Canvas c, float s) {
        tqBand.setStrokeWidth(Math.max(4 * density, 3.2f * s));
        tqEdge.setStrokeWidth(tqBand.getStrokeWidth() + 2 * density);
        tqText.setTextSize(Math.max(9 * density, 6.5f * s));
        List<String> seen = new ArrayList<>();
        for (Treatment t : treatments) {
            if (!t.isTourniquet()) continue;
            String key = t.detail.trim().toLowerCase(java.util.Locale.ROOT);
            int nth = 0;
            for (String k : seen) if (k.equals(key)) nth++;
            seen.add(key);
            for (int k = 0; k < 2; k++) {
                String view = k == 0 ? BodyMap.FRONT : BodyMap.BACK;
                float[] b = BodyMap.tourniquetBand(view, t.detail, nth);
                if (b == null) continue;
                float ox = originX(k), oy = originY();
                // A little past the outline on both sides so the band reads as wrapping the limb.
                float x0 = ox + (b[0] - 0.8f) * s, x1 = ox + (b[2] + 0.8f) * s, y = oy + b[1] * s;
                float mid = (b[0] + b[2]) / 2f;
                if (Math.abs(mid - BodyMap.WIDTH / 2f) < 1f) {
                    // A truncal band has the arms beside it, so it is drawn wider with the label inside.
                    float w = tqBand.getStrokeWidth();
                    tqBand.setStrokeWidth(w * 1.7f); tqEdge.setStrokeWidth(w * 1.7f + 2 * density);
                    c.drawLine(x0, y, x1, y, tqEdge);
                    c.drawLine(x0, y, x1, y, tqBand);
                    tqBand.setStrokeWidth(w); tqEdge.setStrokeWidth(w + 2 * density);
                    float size = tqText.getTextSize();
                    tqText.setTextSize(w * 1.45f);
                    tqText.setColor(0xFF202630);
                    tqText.setTextAlign(Paint.Align.CENTER);
                    c.drawText("TQ", (x0 + x1) / 2f, y + tqText.getTextSize() * 0.36f, tqText);
                    tqText.setTextSize(size);
                    tqText.setColor(Style.AMBER);
                    continue;
                }
                c.drawLine(x0, y, x1, y, tqEdge);
                c.drawLine(x0, y, x1, y, tqBand);
                boolean outerLeft = mid < BodyMap.WIDTH / 2f;
                tqText.setTextAlign(outerLeft ? Paint.Align.RIGHT : Paint.Align.LEFT);
                c.drawText("TQ", outerLeft ? x0 - 2 * density : x1 + 2 * density, y + tqText.getTextSize() * 0.35f, tqText);
            }
        }
    }

    /** A dark rounded label with white text, centred on (cx, cy). */
    private void drawPill(Canvas c, float cx, float cy, float rad, String label) {
        float half = markerText.measureText(label) / 2f + rad * 0.45f;
        pill.set(cx - half, cy - rad * 0.85f, cx + half, cy + rad * 0.85f);
        c.drawRoundRect(pill, rad * 0.85f, rad * 0.85f, pillFill);
        c.drawRoundRect(pill, rad * 0.85f, rad * 0.85f, markerRing);
        c.drawText(label, cx, cy + rad * 0.38f, markerText);
    }

    private Injury burnOn(String region) {
        for (Injury in : injuries) if (in.isBurn() && in.location.equals(region)) return in;
        return null;
    }

    /** Burned regions are shaded by depth; a burn with no depth recorded gets its own colour. */
    private static int burnColour(Injury in) { return burnColour(in.burnDepth); }

    /** Shade for a burn depth; null is a burn whose depth was not recorded. */
    static int burnColour(io.github.vipersq.casualtykit.core.Tccc.BurnDepth d) {
        if (d == null) return 0xFFE0B040;
        switch (d) {
            case SUPERFICIAL: return 0xFFF2B8B0;
            case PARTIAL: return 0xFFE8743B;
            default: return 0xFF9E2A2B;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        // Disabled on a card shown read-only: the touch goes on to the scrolling screen.
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY();
                longFired = false;
                locate(downX, downY, null);
                removeCallbacks(longPressRun);
                if (longPress != null && pressedRegion != null) postDelayed(longPressRun, ViewConfiguration.getLongPressTimeout());
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(e.getX() - downX) > touchSlop || Math.abs(e.getY() - downY) > touchSlop) {
                    removeCallbacks(longPressRun);
                    clearPress();
                }
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPressRun);
                if (pressedRegion != null && !longFired) { locate(downX, downY, listener); performClick(); }
                clearPress();
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPressRun);
                clearPress();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override
    public boolean performClick() { return super.performClick(); }

    private void fireLongPress() {
        if (pressedRegion == null || longPress == null) return;
        longFired = true;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        locate(downX, downY, longPress);
        clearPress();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(longPressRun);
        super.onDetachedFromWindow();
    }

    private void clearPress() { pressedRegion = null; pressedView = null; invalidate(); }

    /** Marks the region under a point as pressed and, when {@code fire} is non-null, reports it there. */
    private void locate(float px, float py, Listener fire) {
        float s = scale();
        if (s <= 0) return;
        for (int k = 0; k < 2; k++) {
            float ux = (px - originX(k)) / s, uy = (py - originY()) / s;
            if (ux < 0 || ux > BodyMap.WIDTH || uy < 0 || uy > BodyMap.HEIGHT) continue;
            String view = k == 0 ? BodyMap.FRONT : BodyMap.BACK;
            BodyMap.Region r = BodyMap.regionAt(view, ux, uy);
            pressedRegion = r; pressedView = r == null ? null : view;
            if (fire != null && r != null) fire.onTap(view, r, ux / BodyMap.WIDTH, uy / BodyMap.HEIGHT);
            return;
        }
        pressedRegion = null; pressedView = null;
    }
}
