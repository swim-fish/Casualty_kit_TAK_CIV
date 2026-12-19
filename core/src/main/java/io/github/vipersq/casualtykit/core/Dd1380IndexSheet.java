package io.github.vipersq.casualtykit.core;

import java.util.Locale;
import java.util.TimeZone;

/**
 * The index pages at the start of each part of a DD Form 1380 batch (plan R3): a heading, then one
 * row per card with its number, label, EVAC, status, time of injury and first page (a PDF) or
 * number of image files (a ZIP's index.pdf). Drawn in the card area of the page, framed as a
 * continuation page, through the same {@link Dd1380Sheet.Painter}, so the app places it on Letter
 * or A4 exactly as it places a card.
 */
public final class Dd1380IndexSheet {

    /** What the heading says beyond the plan: the selection line, the device and the plugin version. */
    public static final class Heading {
        /** From {@link Dd1380Text#byIncident}, {@link Dd1380Text#byList} or {@link Dd1380Text#byHand}. */
        public String selection = "";
        public String callsign = "";
        public String version = "";
    }

    static final float LEFT = 31.5f, RIGHT = 400.5f, TOP = 49.5f, BOTTOM = 589.5f;
    static final float ROW_TOP = 121f, LEAD = 11f, SIZE = 7.5f;
    /** Rows that fit between the column headings and the frame: {@link Dd1380Batch#INDEX_ROWS}. */
    static final int ROWS = (int) ((BOTTOM - 6f - ROW_TOP) / LEAD) + 1;
    /** Column left edges (the last is right-aligned to {@link #RIGHT} - 5). */
    static final float[] COL = { 36f, 62f, 140f, 192f, 282f };
    static final float[] COL_W = { 24f, 72f, 50f, 88f, 80f };

    private final Dd1380Batch.Plan plan;
    private final Dd1380Batch.Part part;
    private final Dd1380.Options o;
    private final Dd1380Text w;
    private final Heading h;
    private final boolean files;

    /** {@code files}: for a ZIP's index.pdf, the last column counts image files and numbers are zero padded. */
    public Dd1380IndexSheet(Dd1380Batch.Plan plan, Dd1380Batch.Part part, Dd1380.Options o, Heading h, boolean files) {
        this.plan = plan; this.part = part; this.o = o; this.h = h; this.files = files;
        this.w = Dd1380Text.of(o.lang);
    }

    public int pageCount() { return part.indexPages; }

    public void draw(int page, Dd1380Sheet.Painter p) {
        int black = 0xFF000000;
        p.line(LEFT, TOP, RIGHT, TOP, 0.72f, black);
        p.line(LEFT, BOTTOM, RIGHT, BOTTOM, 0.72f, black);
        p.line(LEFT, TOP, LEFT, BOTTOM, 0.72f, black);
        p.line(RIGHT, TOP, RIGHT, BOTTOM, 0.72f, black);

        p.text(String.format(Locale.US, w.indexTitle, page + 1, part.indexPages), 40f, 64f, 11f, true, black);
        fit(p, h.selection, 40f, 76f, 352f, 8.5f, false, black);
        fit(p, String.format(Locale.US, w.indexCount, plan.size(), part.number, part.of), 40f, 86.5f, 352f, 7.5f, false, black);
        fit(p, String.format(Locale.US, w.indexSnapshot, when(plan.snapshot), h.callsign, h.version), 40f, 96f, 352f, 7f, false, Dd1380Sheet.FOOT);
        p.line(LEFT, 99.5f, RIGHT, 99.5f, 0.5f, black);

        String[] c = w.indexColumns;
        float head = ROW_TOP - LEAD - 1.5f;
        for (int k = 0; k < 5; k++) fit(p, c[k], COL[k], head, COL_W[k], SIZE, true, black);
        String last = files ? c[6] : c[5];
        p.text(last, RIGHT - 5f - p.textWidth(last, SIZE, true), head, SIZE, true, black);
        p.line(LEFT, head + 2.5f, RIGHT, head + 2.5f, 0.35f, black);

        int from = part.from + page * ROWS, to = Math.min(part.to, from + ROWS);
        float y = ROW_TOP;
        for (int i = from; i < to; i++) {
            Casualty cas = plan.cards.get(i);
            String no = files ? pad(plan.number(i), plan.width()) : String.valueOf(plan.number(i));
            fit(p, no, COL[0], y, COL_W[0], SIZE, false, Dd1380Sheet.INK);
            String label = cas.label();
            float lw = fit(p, label, COL[1], y, plan.newer(i) ? COL_W[1] - 22f : COL_W[1], SIZE, false, Dd1380Sheet.INK);
            if (plan.newer(i)) p.text(w.newerMark(), COL[1] + lw + 2f, y, 5.5f, false, Dd1380Sheet.MARK);
            fit(p, w.evac(Dd1380.evac(cas.precedence)), COL[2], y, COL_W[2], SIZE, false, Dd1380Sheet.INK);
            fit(p, w.listStatus(cas.status), COL[3], y, COL_W[3], SIZE, false, Dd1380Sheet.INK);
            fit(p, Dd1380.injuryTime(cas, o), COL[4], y, COL_W[4], SIZE, false, Dd1380Sheet.INK);
            String where = String.valueOf(files ? plan.pages(i) : plan.firstPage(i));
            p.text(where, RIGHT - 5f - p.textWidth(where, SIZE, false), y, SIZE, false, Dd1380Sheet.INK);
            if ((i - from) % 5 == 4 && i + 1 < to) p.line(LEFT + 4f, y + 3.2f, RIGHT - 4f, y + 3.2f, 0.25f, 0xFFB0B0B0);
            y += LEAD;
        }

        p.text(w.indexFormLine, 32.6f, 600f, 10.5f, true, black);
        if (!w.unofficial.isEmpty()) p.text(w.unofficial, RIGHT - p.textWidth(w.unofficial, 5.6f, false), 598.5f, 5.6f, false, Dd1380Sheet.FOOT);
        String footer = String.format(Locale.US, w.indexFooter, o.version, plan.size(), part.number, part.of, when(o.now));
        float size = 6.5f;
        while (size > 4f && p.textWidth(footer, size, false) > 370f) size -= 0.25f;
        p.text(footer, 32f, 619f, size, false, Dd1380Sheet.FOOT);
    }

    /** yyyy-MM-dd HH:mm in UTC, or in Taiwan time on the zh-TW form. */
    private String when(long t) { return Dd1380.fmt("yyyy-MM-dd HH:mm", t, w.chinese() ? Dd1380.TAIPEI : TimeZone.getTimeZone("UTC")); }

    /** Draws {@code s} shrunk to {@code width}, down to 5 pt, then cut with an ellipsis. Returns the drawn width. */
    private static float fit(Dd1380Sheet.Painter p, String s, float x, float y, float width, float start, boolean bold, int argb) {
        if (s == null || s.isEmpty()) return 0f;
        float size = start;
        while (size > 5f && p.textWidth(s, size, bold) > width) size -= 0.25f;
        String shown = s;
        if (p.textWidth(s, size, bold) > width) {
            int n = s.length();
            while (n > 1 && p.textWidth(s.substring(0, n) + "…", size, bold) > width) n--;
            shown = s.substring(0, n) + "…";
        }
        p.text(shown, x, y, size, bold, argb);
        return p.textWidth(shown, size, bold);
    }

    private static String pad(int v, int width) {
        StringBuilder s = new StringBuilder(String.valueOf(v));
        while (s.length() < width) s.insert(0, '0');
        return s.toString();
    }
}
