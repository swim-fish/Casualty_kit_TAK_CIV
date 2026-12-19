package io.github.vipersq.casualtykit.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws a filled {@link Dd1380.Form} onto the official DD Form 1380 (JUN 2014). Coordinates are the
 * form's own page points (Letter, origin top left), taken from the fields of the official fillable
 * PDF, so values land where a hand would write them. The blank form itself, official body figures
 * included, is a background image of the card area ({@link #BG}); injury marks are moved onto the
 * official figures by body region ({@link Dd1380Figure}).
 *
 * <p>Drawing goes through {@link Painter}, so the same layout runs on an Android canvas (PDF and
 * images) and in plain Java (tests and the reference images under docs/img/dd1380/).
 */
public final class Dd1380Sheet {

    /** What the sheet needs from a drawing surface. Points, origin top left, colours as ARGB. */
    public interface Painter {
        /**
         * The blank form side stretched over {@link #BG}: "front" or "back" for the English form, or
         * the language folder and side ("zh-TW/front") for a translated one.
         */
        void background(String side, float x0, float y0, float x1, float y1);
        void line(float x0, float y0, float x1, float y1, float width, int argb);
        /** A closed outline, stroked only. */
        void outline(float[] xy, float width, int argb);
        void text(String s, float x, float baseline, float size, boolean bold, int argb);
        float textWidth(String s, float size, boolean bold);
    }

    public static final String FRONT = "front", BACK = "back";
    /** Where the background image goes: the card with its "DD Form 1380" line, page points. */
    public static final float[] BG = { 24f, 42f, 408f, 608f };
    /** The card area of an image file: the background plus the generated footer line. */
    public static final float[] CROP = { 24f, 42f, 408f, 628f };
    /** Letter and A4 page sizes in points. */
    public static final float LETTER_W = 612f, LETTER_H = 792f, A4_W = 595f, A4_H = 842f;
    /** The card's centre across the Letter page; on A4 the card is moved to the page centre (R1.2). */
    public static final float CARD_CENTRE_X = (31.5f + 400.5f) / 2f;

    /**
     * Places that differ on the zh-TW form, which lays out Mechanism of Injury and the C / A / B
     * treatment rows anew (atak_docs tools/dd1380_zh.py): check boxes by their top left, fields by
     * their rectangle. Kept equal to assets/dd1380/zh-TW/layout.json by Dd1380SheetTest.
     */
    static final Map<String, float[]> ZH_LAYOUT;
    static {
        Map<String, float[]> zh = new HashMap<>();
        zh.put("name", new float[] { 107.3f, 101.4f, 284.0f, 112.4f });
        zh.put("mechanismOther", new float[] { 323.7f, 187.8f, 397.4f, 198.8f });
        zh.put("moi.ARTILLERY", new float[] { 43.7f, 174.6f });
        zh.put("moi.BLUNT", new float[] { 102.7f, 174.6f });
        zh.put("moi.BURN", new float[] { 161.7f, 174.6f });
        zh.put("moi.FALL", new float[] { 220.7f, 174.6f });
        zh.put("moi.GRENADE", new float[] { 279.7f, 174.6f });
        zh.put("moi.GSW", new float[] { 338.7f, 174.6f });
        zh.put("moi.IED", new float[] { 43.7f, 188.8f });
        zh.put("moi.LANDMINE", new float[] { 102.7f, 188.8f });
        zh.put("moi.MVC", new float[] { 161.7f, 188.8f });
        zh.put("moi.RPG", new float[] { 220.7f, 188.8f });
        zh.put("moi.OTHER", new float[] { 279.7f, 188.8f });
        zh.put("tqExtremity", new float[] { 156.7f, 102.0f });
        zh.put("tqJunctional", new float[] { 200.2f, 102.0f });
        zh.put("tqTruncal", new float[] { 245.2f, 102.0f });
        zh.put("dressingHemostatic", new float[] { 156.7f, 116.6f });
        zh.put("dressingPressure", new float[] { 200.2f, 116.6f });
        zh.put("dressingOther", new float[] { 243.7f, 116.6f });
        zh.put("airwayIntact", new float[] { 88.0f, 131.2f });
        zh.put("npa", new float[] { 150.0f, 131.2f });
        zh.put("cric", new float[] { 231.4f, 131.2f });
        zh.put("etTube", new float[] { 88.0f, 145.6f });
        zh.put("sga", new float[] { 178.3f, 145.6f });
        zh.put("o2", new float[] { 88.0f, 160.6f });
        zh.put("needleD", new float[] { 131.5f, 160.6f });
        zh.put("chestTube", new float[] { 185.0f, 160.6f });
        zh.put("chestSeal", new float[] { 228.5f, 160.6f });
        zh.put("tqType", new float[] { 301.7f, 100.5f, 397.0f, 111.5f });
        zh.put("dressingType", new float[] { 301.7f, 115.1f, 397.0f, 126.1f });
        zh.put("airwayType", new float[] { 301.7f, 144.1f, 397.0f, 155.1f });
        zh.put("breathingType", new float[] { 301.7f, 159.1f, 397.0f, 170.1f });
        ZH_LAYOUT = Collections.unmodifiableMap(zh);
    }

    static final int INK = 0xFF0D2A6B, MARK = 0xFFB00020, FOOT = 0xFF555555;
    public static final float VALUE = 8.5f;
    static final float MIN = 5f, BOX = 9f;

    private final Dd1380.Form f;
    /** Values that did not fit their field at the smallest size; they go on the continuation. */
    private final List<String> overflow = new ArrayList<>();
    private boolean measuring;
    private List<List<String>> contPages;

    /** Measures every field with {@code metrics} first, so what does not fit is listed on the continuation. */
    public Dd1380Sheet(Dd1380.Form f, Painter metrics) {
        this.f = f;
        measuring = true;
        Painter quiet = new Painter() {
            @Override public void background(String s, float a, float b, float c, float d) {}
            @Override public void line(float a, float b, float c, float d, float w, int argb) {}
            @Override public void outline(float[] xy, float w, int argb) {}
            @Override public void text(String s, float x, float y, float size, boolean bold, int argb) {}
            @Override public float textWidth(String s, float size, boolean bold) { return metrics.textWidth(s, size, bold); }
        };
        front(quiet); back(quiet);
        measuring = false;
        List<String> all = new ArrayList<>(f.continuation);
        if (!overflow.isEmpty()) {
            all.add(f.text.fieldsCut);
            for (String o : overflow) all.add("  " + o);
        }
        contPages = paginate(all, metrics);
    }

    /** 2 sides plus the continuation pages. */
    public int pageCount() { return 2 + contPages.size(); }

    public int continuationPages() { return contPages.size(); }

    /** Draws page {@code i}: 0 front, 1 back, 2.. continuation. */
    public void draw(int i, Painter p) {
        if (i == 0) front(p);
        else if (i == 1) back(p);
        else continuation(i - 2, p);
    }

    // ---------------------------------------------------------------- front

    void front(Painter p) {
        p.background(side(FRONT), BG[0], BG[1], BG[2], BG[3]);
        field(p, "Battle Roster #", f.battleRoster, 198.4f, 67.6f, 341.7f, 79.6f);
        evac(p, 152.0f, 207.0f, 265.9f, 84.8f);
        field(p, "Name", f.name, at("name", 107.3f, 101.4f, 295.1f, 112.4f));
        field(p, "Last 4", f.last4, 343.5f, 101.4f, 397.4f, 112.4f);
        if (Casualty.MALE.equals(f.sex)) tick(p, 62.1f, 121.1f, BOX);
        if (Casualty.FEMALE.equals(f.sex)) tick(p, 88.4f, 121.1f, BOX);
        field(p, "Date", f.date, 198.4f, 120.1f, 274.1f, 131.1f);
        field(p, "Time", f.time, 312.5f, 120.1f, 376.4f, 131.1f);
        field(p, "Service", f.service, 84.7f, 138.9f, 134.0f, 149.9f);
        field(p, "Unit", f.unit, 167.6f, 138.9f, 260.2f, 149.9f);
        field(p, "Allergies", f.allergies, 330.9f, 138.9f, 397.4f, 149.9f);

        float[][] moi = { { 43.7f, 174.6f }, { 114.9f, 174.6f }, { 162.8f, 174.6f }, { 208.2f, 174.6f }, { 250.1f, 174.6f },
                { 316.7f, 174.6f }, { 364.7f, 174.6f }, { 43.7f, 188.8f }, { 114.9f, 188.8f }, { 163.4f, 188.8f }, { 208.2f, 188.8f } };
        for (Tccc.Mechanism m : f.mechanisms) tick(p, at("moi." + m.name(), moi[m.ordinal()]), BOX);
        field(p, "Mechanism, other", f.mechanismOther, at("mechanismOther", 268.1f, 187.8f, 397.4f, 198.8f));

        marks(p);
        tq(p, Dd1380.Limb.R_ARM, 74.9f, 237.5f, 252.7f);
        tq(p, Dd1380.Limb.R_LEG, 74.9f, 411.6f, 426.8f);
        tq(p, Dd1380.Limb.L_ARM, 249.4f, 237.6f, 252.4f);
        tq(p, Dd1380.Limb.L_LEG, 249.4f, 409.3f, 424.5f);

        for (int i = 0; i < f.vitals.size() && i < Dd1380.VITALS_COLUMNS; i++) {
            Dd1380.VitalsColumn v = f.vitals.get(i);
            float x0 = 163.2f + 60.5f * i, x1 = x0 + 51.9f;
            field(p, "Vitals time", v.time, x0, 465.2f, x1, 476.2f);
            field(p, "Pulse", v.pulse, x0, 483.5f, x1, 494.5f);
            String[] bp = v.bp.isEmpty() ? new String[] { "", "" } : v.bp.split("/", -1);
            field(p, "Systolic", bp[0], x0, 501.8f, x0 + 19.5f, 512.8f);
            field(p, "Diastolic", bp.length > 1 ? bp[1] : "", x0 + 32.4f, 501.8f, x1, 512.8f);
            field(p, "Respiratory rate", v.rr, x0, 520.1f, x1, 531.1f);
            field(p, "SpO2", v.spo2, x0, 538.3f, x1, 549.3f);
            field(p, "AVPU", v.avpu, x0, 556.6f, x1, 567.6f);
            field(p, "Pain", v.pain, x0, 574.9f, x1, 585.9f);
        }
        if (f.cut.contains("vitals")) note(p, f.text.vitalsCut, 220f, 460.5f);
        footer(p);
    }

    private void evac(Painter p, float urgent, float priority, float routine, float y) {
        if (f.evac == null) return;
        tick(p, f.evac == Dd1380.Evac.URGENT ? urgent : f.evac == Dd1380.Evac.PRIORITY ? priority : routine, y, BOX);
    }

    private void tq(Painter p, Dd1380.Limb limb, float x0, float typeY, float timeY) {
        Dd1380.Tq t = f.tourniquets.get(limb);
        if (t == null) return;
        field(p, "TQ type", t.type, x0, typeY, x0 + 42.6f, typeY + 11f);
        field(p, "TQ time", t.time, x0, timeY, x0 + 42.6f, timeY + 11f);
    }

    /** An X on the official figure at the same body spot as on the card screen (see {@link Dd1380Figure}). */
    private void marks(Painter p) {
        float arm = 3.2f;
        for (Dd1380.Mark m : f.marks) {
            float[] at = Dd1380Figure.place(m.view, m.x, m.y);
            float cx = at[0], cy = at[1];
            p.line(cx - arm, cy - arm, cx + arm, cy + arm, 1.3f, MARK);
            p.line(cx - arm, cy + arm, cx + arm, cy - arm, 1.3f, MARK);
            if (!m.label.isEmpty()) p.text(m.label, cx + arm + 1f, cy + 2f, 6f, true, MARK);
        }
    }

    // ---------------------------------------------------------------- back

    void back(Painter p) {
        p.background(side(BACK), BG[0], BG[1], BG[2], BG[3]);
        field(p, "Battle Roster #", f.battleRoster, 201.8f, 53.7f, 345.0f, 65.7f);
        evac(p, 155.3f, 210.3f, 269.2f, 71.8f);

        if (f.tqExtremity) tick(p, at("tqExtremity", 78.7f, 105.3f), BOX);
        if (f.tqJunctional) tick(p, at("tqJunctional", 145.1f, 105.3f), BOX);
        if (f.tqTruncal) tick(p, at("tqTruncal", 217.5f, 105.3f), BOX);
        field(p, "TQ type", f.tqType, at("tqType", 301.7f, 104.3f, 397.0f, 115.3f));
        if (f.dressingHemostatic) tick(p, at("dressingHemostatic", 107.3f, 123.9f), BOX);
        if (f.dressingPressure) tick(p, at("dressingPressure", 182.5f, 123.9f), BOX);
        if (f.dressingOther) tick(p, at("dressingOther", 245.9f, 123.9f), BOX);
        field(p, "Dressing type", f.dressingType, at("dressingType", 301.7f, 122.9f, 397.0f, 133.9f));
        if (f.airwayIntact) tick(p, at("airwayIntact", 56.3f, 143.9f), BOX);
        if (f.npa) tick(p, at("npa", 100.5f, 143.9f), BOX);
        if (f.cric) tick(p, at("cric", 140.4f, 143.9f), BOX);
        if (f.etTube) tick(p, at("etTube", 182.5f, 143.9f), BOX);
        if (f.sga) tick(p, at("sga", 245.9f, 143.9f), BOX);
        field(p, "Airway type", f.airwayType, at("airwayType", 301.7f, 142.9f, 397.0f, 153.9f));
        if (f.o2) tick(p, at("o2", 56.3f, 163.9f), BOX);
        if (f.needleD) tick(p, at("needleD", 86.8f, 163.9f), BOX);
        if (f.chestTube) tick(p, at("chestTube", 150.9f, 163.9f), BOX);
        if (f.chestSeal) tick(p, at("chestSeal", 227.8f, 163.9f), BOX);
        field(p, "Breathing type", f.breathingType, at("breathingType", 301.7f, 162.9f, 397.0f, 173.9f));

        rows(p, "Fluid", f.fluids, new float[] { 198.3f, 216.5f }, 248.9f, 293.1f, 300.0f, 344.2f);
        rows(p, "Blood product", f.blood, new float[] { 235.0f, 253.1f }, 248.9f, 293.1f, 300.0f, 344.2f);
        rows(p, "Analgesic", f.analgesics, new float[] { 288.8f, 306.3f, 324.8f }, 249.6f, 293.8f, 300.7f, 344.9f);
        rows(p, "Antibiotic", f.antibiotics, new float[] { 343.0f, 361.3f }, 249.6f, 293.8f, 300.7f, 344.9f);
        rows(p, "Other medication", f.otherMeds, new float[] { 379.8f, 398.0f }, 249.6f, 293.8f, 300.7f, 344.9f);
        // One marker in the free space of the Treatments heading names every table that was cut.
        StringBuilder cut = new StringBuilder();
        String[][] tables = { { "fluids", "Fluid" }, { "blood", "Blood" }, { "analgesics", "Analgesic" },
                { "antibiotics", "Antibiotic" }, { "otherMeds", "Other med" } };
        for (String[] t : tables) if (f.cut.contains(t[0])) cut.append(cut.length() == 0 ? "" : f.text.listSep).append(f.text.field(t[1]));
        if (cut.length() > 0) {
            String m = String.format(f.text.moreTables, cut);
            if (p.textWidth("(" + m + ")", 6f, false) > 105f) m = f.text.moreRows;
            note(p, m, 251f, 97.5f);
        }

        if (f.combatPillPack) tick(p, 86.3f, 419.0f, BOX);
        if (f.eyeShieldR || f.eyeShieldL) tick(p, 196.9f, 419.0f, BOX);
        if (f.eyeShieldR) tick(p, 272.8f, 418.5f, 10f);
        if (f.eyeShieldL) tick(p, 298.4f, 418.5f, 10f);
        if (f.splint) tick(p, 330.8f, 419.0f, BOX);
        if (f.hypothermia) tick(p, 59.6f, 433.9f, BOX);
        field(p, "Other type", f.otherType, 231.7f, 432.9f, 396.9f, 443.9f);

        notes(p, 41.7f, 465.4f, 397.8f, 555.0f);
        field(p, "First responder", f.responderName, 120.4f, 573.5f, 288.6f, 585.5f);
        field(p, "First responder last 4", f.responderLast4, 344.3f, 573.5f, 396.9f, 585.5f);
        footer(p);
    }

    private void rows(Painter p, String what, List<Dd1380.Row> rows, float[] ys, float amount0, float amount1, float route0, float route1) {
        for (int i = 0; i < rows.size() && i < ys.length; i++) {
            Dd1380.Row r = rows.get(i);
            float y0 = ys[i], y1 = y0 + 11f;
            field(p, what, r.name, 138.9f, y0, 240.8f, y1);
            field(p, what + " amount", r.amount, amount0, y0, amount1, y1);
            field(p, what + " route", r.route, route0, y0, route1, y1);
            field(p, what + " time", r.time, 352.8f, y0, 397.0f, y1);
        }
    }

    private void notes(Painter p, float x0, float y0, float x1, float y1) {
        if (f.notes.isEmpty()) return;
        float lead = Math.min(11f, (y1 - y0) / f.notes.size());
        float size = Math.min(VALUE, lead * 0.82f);
        float y = y0 + lead * 0.85f;
        for (String line : f.notes) {
            fitted(p, "Notes", line, x0 + 2f, y, x1 - x0 - 4f, size);
            y += lead;
        }
    }

    // ---------------------------------------------------------------- continuation

    private static final float CONT_TOP = 92f, CONT_BOTTOM = 600f, CONT_LEAD = 11f, CONT_SIZE = 8.5f, CONT_W = 360f;

    private List<List<String>> paginate(List<String> all, Painter m) {
        List<List<String>> pages = new ArrayList<>();
        if (all.isEmpty()) return pages;
        List<String> wrapped = new ArrayList<>();
        for (String line : all) wrapped.addAll(wrap(line, m));
        int per = (int) ((CONT_BOTTOM - CONT_TOP) / CONT_LEAD);
        for (int i = 0; i < wrapped.size(); i += per) pages.add(wrapped.subList(i, Math.min(wrapped.size(), i + per)));
        return pages;
    }

    /**
     * Wraps by measured width, breaking as {@link Dd1380#breakAt} does; a continuation line keeps the
     * leading spaces of its source line.
     */
    private static List<String> wrap(String line, Painter m) {
        List<String> out = new ArrayList<>();
        int indent = 0;
        while (indent < line.length() && line.charAt(indent) == ' ') indent++;
        String pad = line.substring(0, indent) + "    ";
        String rest = line;
        while (m.textWidth(rest, CONT_SIZE, false) > CONT_W) {
            int cut = rest.length();
            while (cut > 1 && m.textWidth(rest.substring(0, cut), CONT_SIZE, false) > CONT_W) cut--;
            cut = Dd1380.breakAt(rest, cut, indent + 4);
            out.add(rest.substring(0, cut));
            rest = pad + rest.substring(cut).trim();
        }
        out.add(rest);
        return out;
    }

    private void continuation(int index, Painter p) {
        List<String> lines = contPages.get(index);
        int black = 0xFF000000;
        p.line(31.5f, 49.5f, 400.5f, 49.5f, 0.72f, black);
        p.line(31.5f, 589.5f, 400.5f, 589.5f, 0.72f, black);
        p.line(31.5f, 49.5f, 31.5f, 589.5f, 0.72f, black);
        p.line(400.5f, 49.5f, 400.5f, 589.5f, 0.72f, black);
        p.text(String.format(f.text.contTitle, index + 1, contPages.size()), 40f, 64f, 11f, true, black);
        String who = (f.battleRoster.isEmpty() ? "" : f.text.contRoster + f.battleRoster + "   ") + (f.name.isEmpty() ? "" : f.text.contName + f.name);
        fitted(p, "Continuation header", who, 40f, 79f, 352f, 9f);
        p.line(31.5f, 84f, 400.5f, 84f, 0.5f, black);
        float y = CONT_TOP + CONT_SIZE;
        for (String line : lines) {
            boolean head = !line.startsWith(" ");
            p.text(line, 40f, y, CONT_SIZE, head, head ? black : INK);
            y += CONT_LEAD;
        }
        p.text(f.text.contFooter, 32.6f, 600f, 10.5f, true, black);
        if (!f.text.unofficial.isEmpty()) p.text(f.text.unofficial, 400.5f - p.textWidth(f.text.unofficial, 5.6f, false), 598.5f, 5.6f, false, FOOT);
        footer(p);
    }

    // ---------------------------------------------------------------- helpers

    private void footer(Painter p) {
        if (f.footer.isEmpty()) return;
        float size = 6.5f;
        while (size > 4f && p.textWidth(f.footer, size, false) > 370f) size -= 0.25f;
        p.text(f.footer, 32f, 619f, size, false, FOOT);
    }

    private void note(Painter p, String s, float x, float baseline) {
        String shown = f.text.chinese() ? s.startsWith("（") ? s : "（" + s + "）" : "(" + s + ")";
        p.text(shown, x, baseline, 6f, false, MARK);
    }

    /** The background image name of a side in the form's language. */
    private String side(String side) { return f.text.chinese() ? f.text.lang + "/" + side : side; }

    /** A place on the form in its language: the zh-TW layout where it differs, else the English one. */
    private float[] at(String key, float... english) {
        float[] zh = f.text.chinese() ? ZH_LAYOUT.get(key) : null;
        return zh != null ? zh : english;
    }

    private static void tick(Painter p, float[] xy, float size) { tick(p, xy[0], xy[1], size); }

    private void field(Painter p, String name, String value, float[] r) { field(p, name, value, r[0], r[1], r[2], r[3]); }

    /** An X filling a check box whose top left is (x, y). */
    private static void tick(Painter p, float x, float y, float size) {
        float in = 1.3f;
        p.line(x + in, y + in, x + size - in, y + size - in, 1.4f, INK);
        p.line(x + in, y + size - in, x + size - in, y + in, 1.4f, INK);
    }

    /** A value on the line of a field, shrunk to fit; cut with an ellipsis (and listed) only below {@link #MIN}. */
    private void field(Painter p, String name, String value, float x0, float y0, float x1, float y1) {
        if (value == null || value.isEmpty()) return;
        float h = y1 - y0;
        fitted(p, name, value, x0 + 1f, y0 + h * 0.82f, x1 - x0 - 2f, Math.min(VALUE, h * 0.85f));
    }

    private void fitted(Painter p, String name, String value, float x, float baseline, float width, float start) {
        float size = start;
        while (size > MIN && p.textWidth(value, size, false) > width) size -= 0.25f;
        String shown = value;
        if (p.textWidth(value, size, false) > width) {
            if (measuring) overflow.add(f.text.field(name) + f.text.colon + value);
            int n = value.length();
            while (n > 1 && p.textWidth(value.substring(0, n) + "…", size, false) > width) n--;
            shown = value.substring(0, n) + "…";
        }
        p.text(shown, x, baseline, size, false, INK);
    }

    /** The page offset that puts the card where R1.2 wants it: as on the form for Letter, centred for A4. */
    public static float offsetX(boolean a4) { return a4 ? A4_W / 2f - CARD_CENTRE_X : 0f; }
}
