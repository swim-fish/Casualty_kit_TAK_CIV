package io.github.vipersq.casualtykit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

/**
 * Draws the three fixture cards (R6.2) with plain Java into build/dd1380/. With
 * CASUALTYKIT_WRITE_DD1380=1 the images are also written to docs/img/dd1380/ as the reference.
 */
class Dd1380SheetTest {
    static final float DPI = 200f;
    static final File ASSETS = new File("../app/src/main/assets/dd1380");

    /** A Painter over Java2D, the plain-Java twin of the Android one. */
    static class AwtPainter implements Dd1380Sheet.Painter {
        final Graphics2D g;
        final Map<String, BufferedImage> backgrounds = new HashMap<>();
        AwtPainter(Graphics2D g) { this.g = g; }
        Font font(float size, boolean bold) { return new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, 10).deriveFont(size); }
        @Override public void background(String side, float x0, float y0, float x1, float y1) {
            try {
                BufferedImage img = backgrounds.get(side);
                if (img == null) backgrounds.put(side, img = ImageIO.read(new File(ASSETS, side + ".png")));
                g.drawImage(img, Math.round(x0), Math.round(y0), Math.round(x1 - x0), Math.round(y1 - y0), null);
            } catch (Exception e) { throw new RuntimeException(e); }
        }
        @Override public void line(float x0, float y0, float x1, float y1, float w, int argb) {
            g.setColor(new Color(argb, true)); g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Float(x0, y0, x1, y1));
        }
        @Override public void outline(float[] xy, float w, int argb) {
            Path2D.Float path = new Path2D.Float();
            path.moveTo(xy[0], xy[1]);
            for (int k = 2; k < xy.length; k += 2) path.lineTo(xy[k], xy[k + 1]);
            path.closePath();
            g.setColor(new Color(argb, true)); g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(path);
        }
        @Override public void text(String s, float x, float baseline, float size, boolean bold, int argb) {
            g.setColor(new Color(argb, true)); g.setFont(font(size, bold)); g.drawString(s, x, baseline);
        }
        @Override public float textWidth(String s, float size, boolean bold) {
            return (float) g.getFontMetrics(font(size, bold)).getStringBounds(s, g).getWidth();
        }
    }

    static BufferedImage page(Dd1380Sheet sheet, int i) {
        float[] c = Dd1380Sheet.CROP;
        float k = DPI / 72f;
        BufferedImage img = new BufferedImage(Math.round((c[2] - c[0]) * k), Math.round((c[3] - c[1]) * k), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE); g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.scale(k, k); g.translate(-c[0], -c[1]);
        sheet.draw(i, new AwtPainter(g));
        g.dispose();
        return img;
    }

    static Dd1380Sheet sheet(Casualty c) { return sheet(c, Dd1380Text.EN); }

    static Dd1380Sheet sheet(Casualty c, String lang) {
        BufferedImage scratch = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        Dd1380.Options o = Dd1380Test.opts();
        o.lang = lang;
        return new Dd1380Sheet(Dd1380.of(c, o), new AwtPainter(scratch.createGraphics()));
    }

    /** Every text the sheet draws on its continuation pages. */
    static String continuationText(Dd1380Sheet f) {
        BufferedImage img = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        StringBuilder all = new StringBuilder();
        Dd1380Sheet.Painter collect = new AwtPainter(img.createGraphics()) {
            @Override public void text(String s, float x, float baseline, float size, boolean bold, int argb) { all.append(s).append('\n'); }
            @Override public void background(String side, float x0, float y0, float x1, float y1) {}
        };
        for (int i = 2; i < f.pageCount(); i++) f.draw(i, collect);
        return all.toString();
    }

    static Casualty empty() {
        Casualty c = new Casualty();
        c.uid = "CASKIT-00000000-0000-0000-0000-000000000000";
        c.nationality = Tccc.Nationality.US_MILITARY;
        return c;
    }

    /** One mark at the centre of every region of both views, to check the placing by eye. */
    static Casualty regions() {
        Casualty c = empty();
        c.uid = "CASKIT-00000000-0000-0000-0000-00000000regn";
        for (String v : new String[] { BodyMap.FRONT, BodyMap.BACK })
            for (BodyMap.Region r : BodyMap.regions(v)) {
                float[] m = r.centre();
                c.injuries.add(new Injury(r.name, "Mark").at(v, m[0] / BodyMap.WIDTH, m[1] / BodyMap.HEIGHT));
                c.injuries.add(new Injury(r.name, "Mark").at(v, m[0] / BodyMap.WIDTH, (r.y0 + 1.5f) / BodyMap.HEIGHT));
            }
        return c;
    }

    static Casualty full() {
        Casualty c = Dd1380Test.typical();
        c.uid = "CASKIT-99999999-8888-7777-6666-555555550001";
        c.name = "林小明 (LIN, HSIAO-MING)";
        c.allergies = "Penicillin, sulfa drugs, latex, shellfish and iodine contrast";
        c.mechanismOther = "Building collapse";
        c.injuries.add(new Injury("R forearm", "Fracture").at(BodyMap.FRONT, 0.16f, 0.42f));
        for (int i = 1; i <= 5; i++) c.vitals.add(new Vitals(Dd1380Test.T + i * 600_000L).pulse(100 + i).bp(100 - i, 60).rr(20 + i).spo2(95).pain(6));
        c.treatments.add(new Treatment(Dd1380Test.T + 60_000, Tccc.March.M, Treatment.TQ_EXTREMITY, "R arm, CAT"));
        c.treatments.add(new Treatment(Dd1380Test.T + 70_000, Tccc.March.M, Treatment.TQ_JUNCTIONAL, "Junctional"));
        for (int i = 0; i < 3; i++) c.treatments.add(new Treatment(Dd1380Test.T + 400_000 + i * 60_000, Tccc.March.C, Treatment.FLUID, "LR 250 ml IV"));
        c.treatments.add(new Treatment(Dd1380Test.T + 500_000, Tccc.March.MEDS, Treatment.ANALGESIC, "Fentanyl 800 mcg OTFC"));
        c.treatments.add(new Treatment(Dd1380Test.T + 520_000, Tccc.March.MEDS, Treatment.ANALGESIC, "Ketamine 20 mg IV"));
        c.treatments.add(new Treatment(Dd1380Test.T + 540_000, Tccc.March.MEDS, Treatment.ANALGESIC, "Ketamine 20 mg IV"));
        c.notes = "傷患意識清楚，左大腿槍傷，已上止血帶。Found prone near the vehicle, helmet on, weapon cleared and handed to the squad leader. "
                + "Moved by litter to the CCP at 1145. Second TQ on the R arm after bleeding restarted. Watch for hypothermia: wet uniform, rain. "
                + "Family contact unknown. Personal effects bagged with the casualty: wallet, phone, ring. Evac by ground ambulance requested; "
                + "landing zone too small for rotary wing. Re-check all TQs every 15 minutes and at every handover point on the way.";
        c.firstResponder = "SMITH, ALEXANDER";
        return c;
    }

    void write(String name, Dd1380Sheet s) throws Exception {
        File out = new File("build/dd1380");
        out.mkdirs();
        File ref = "1".equals(System.getenv("CASUALTYKIT_WRITE_DD1380")) ? new File("../docs/img/dd1380") : null;
        if (ref != null) ref.mkdirs();
        for (int i = 0; i < s.pageCount(); i++) {
            String file = name + "-" + (i == 0 ? "front" : i == 1 ? "back" : "cont" + (i - 1)) + ".png";
            BufferedImage img = page(s, i);
            ImageIO.write(img, "png", new File(out, file));
            if (ref != null) ImageIO.write(img, "png", new File(ref, file));
        }
    }

    @Test void fixturesAreDrawn() throws Exception {
        assertTrue(new File(ASSETS, "front.png").isFile(), "background images in the app assets");
        Dd1380Sheet e = sheet(empty()), t = sheet(Dd1380Test.typical()), f = sheet(full());
        assertEquals(2, e.pageCount());
        assertEquals(2, t.pageCount());
        assertTrue(f.pageCount() > 2, "the full card goes on to a continuation page");
        write("empty", e); write("typical", t); write("full", f);
        assertTrue(new File(ASSETS, "zh-TW/front.png").isFile(), "zh-TW background images");
        write("typical-zh", sheet(Dd1380Test.typical(), Dd1380Text.ZH_TW));
        write("full-zh", sheet(full(), Dd1380Text.ZH_TW));
        File out = new File("build/dd1380");
        ImageIO.write(page(sheet(regions()), 0), "png", new File(out, "regions-front.png"));
        BufferedImage front = page(t, 0);
        assertEquals(1067, front.getWidth(), "card area at 200 dpi");
        assertEquals(1628, front.getHeight());
    }

    @Test void aValueTooLongForItsFieldIsListedOnTheContinuation() {
        Dd1380Sheet f = sheet(full());
        BufferedImage img = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        StringBuilder all = new StringBuilder();
        Dd1380Sheet.Painter collect = new AwtPainter(img.createGraphics()) {
            @Override public void text(String s, float x, float baseline, float size, boolean bold, int argb) { all.append(s).append('\n'); }
            @Override public void background(String side, float x0, float y0, float x1, float y1) {}
        };
        for (int i = 2; i < f.pageCount(); i++) f.draw(i, collect);
        assertTrue(all.indexOf("Fields cut on the form") >= 0);
        assertTrue(all.indexOf("Allergies: Penicillin, sulfa drugs") >= 0, all.toString());
        assertTrue(all.indexOf("Fluid (all 4):") >= 0);
    }

    @Test void theChineseContinuationUsesChineseHeadings() {
        String all = continuationText(sheet(full(), Dd1380Text.ZH_TW));
        assertTrue(all.contains("表單上被截斷的欄位（全文）："), all);
        assertTrue(all.contains("藥物過敏：Penicillin, sulfa drugs"), all);
        assertTrue(all.contains("輸液（全部 4 筆）："), all);
        assertTrue(all.contains("備註（全部）："), all);
        assertTrue(all.contains("TCCC 傷患卡－續頁 1／"), all);
        assertTrue(all.contains("非官方中文翻譯"), all);
        assertFalse(all.contains("Fields cut on the form"), all);
    }

    @Test void theChineseLayoutMatchesTheAssetFile() throws Exception {
        // layout.json comes from atak_docs tools/dd1380_zh.py with the zh-TW background images.
        String json = new String(java.nio.file.Files.readAllBytes(new File(ASSETS, "zh-TW/layout.json").toPath()), "UTF-8");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"(\\w+)\":\\s*\\[([-0-9.,\\s]+)\\]").matcher(json);
        int n = 0;
        while (m.find()) {
            String key = m.group(1);
            String full = json.substring(0, m.start()).contains("\"moi\"") && json.substring(0, m.start()).lastIndexOf("\"moi\"") > json.substring(0, m.start()).lastIndexOf("}") ? "moi." + key : key;
            float[] want = Dd1380Sheet.ZH_LAYOUT.get(full);
            assertNotNull(want, full);
            String[] v = m.group(2).trim().split("\\s*,\\s*");
            assertEquals(want.length, v.length, full);
            for (int i = 0; i < v.length; i++) assertEquals(Float.parseFloat(v[i]), want[i], 0.05f, full);
            n++;
        }
        assertEquals(Dd1380Sheet.ZH_LAYOUT.size(), n, "every place in the file and no other");
    }

    /** What a page draws: lines (ticks and marks) and the values, without the form's own words. */
    static java.util.List<String> drawn(Dd1380Sheet s, Dd1380.Form f, int page) {
        BufferedImage img = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        java.util.List<String> out = new java.util.ArrayList<>();
        s.draw(page, new AwtPainter(img.createGraphics()) {
            @Override public void line(float x0, float y0, float x1, float y1, float w, int argb) { out.add("line " + argb); }
            @Override public void text(String t, float x, float baseline, float size, boolean bold, int argb) {
                // Dates and clock times are written differently (13-DEC-26 1128Z, 2026-12-13 19:28): compared as such.
                if (argb == Dd1380Sheet.INK && !f.notes.contains(t))
                    out.add(t.matches("\\d{2}-[A-Z]{3}-\\d{2}|\\d{4}-\\d{2}-\\d{2}") ? "<date>" : t.matches("\\d{4}[ZL]?|\\d{2}:\\d{2}") ? "<time>" : t);
            }
            @Override public void background(String side, float x0, float y0, float x1, float y1) {}
        });
        java.util.Collections.sort(out);
        return out;
    }

    @Test void theSameCardShowsTheSameMarksAndValuesInBothLanguages() {
        for (Casualty c : new Casualty[] { Dd1380Test.typical(), full(), regions() }) {
            Dd1380.Options en = Dd1380Test.opts(), zh = Dd1380Test.opts();
            zh.lang = Dd1380Text.ZH_TW;
            Dd1380.Form fe = Dd1380.of(c, en), fz = Dd1380.of(c, zh);
            Dd1380Sheet se = sheet(c, Dd1380Text.EN), sz = sheet(c, Dd1380Text.ZH_TW);
            assertEquals(se.pageCount(), sz.pageCount(), c.uid);
            for (int page = 0; page < 2; page++)
                assertEquals(drawn(se, fe, page), drawn(sz, fz, page), c.uid + " page " + page);
            assertEquals(fe.notes.size(), fz.notes.size(), c.uid);
        }
    }

    @Test void everyChineseCheckBoxPlaceIsABoxOnTheChineseForm() throws Exception {
        float k = 300f / 72f;
        BufferedImage front = ImageIO.read(new File(ASSETS, "zh-TW/front.png")), back = ImageIO.read(new File(ASSETS, "zh-TW/back.png"));
        for (Map.Entry<String, float[]> e : Dd1380Sheet.ZH_LAYOUT.entrySet()) {
            if (e.getValue().length != 2) continue;
            BufferedImage img = e.getKey().startsWith("moi.") ? front : back;
            float x = e.getValue()[0], y = e.getValue()[1];
            // The frame runs along the top and the left of the box; its inside is blank.
            assertTrue(dark(img, (x + 4.5f - 24f) * k, (y - 42f) * k), e.getKey() + " top edge");
            assertTrue(dark(img, (x - 24f) * k, (y + 4.5f - 42f) * k), e.getKey() + " left edge");
            assertFalse(dark(img, (x + 4.5f - 24f) * k, (y + 4.5f - 42f) * k), e.getKey() + " inside");
        }
    }

    /** Any dark pixel within 2 px of (x, y). */
    static boolean dark(BufferedImage img, float x, float y) {
        for (int dx = -2; dx <= 2; dx++)
            for (int dy = -2; dy <= 2; dy++) {
                int px = Math.round(x) + dx, py = Math.round(y) + dy;
                if (px < 0 || py < 0 || px >= img.getWidth() || py >= img.getHeight()) continue;
                if ((img.getRGB(px, py) & 0xFF) < 100) return true;
            }
        return false;
    }

    @Test void everyBodyRegionHasAPlaceOnTheOfficialFigure() {
        assertTrue(Dd1380Figure.complete());
        // Region centres land inside the official figure boxes, on the same side of the body.
        for (String v : new String[] { BodyMap.FRONT, BodyMap.BACK }) {
            float[] box = BodyMap.BACK.equals(v) ? Dd1380Figure.BACK_BOX : Dd1380Figure.FRONT_BOX;
            float mid = (box[0] + box[2]) / 2f;
            for (BodyMap.Region r : BodyMap.regions(v)) {
                float[] c = r.centre();
                float[] at = Dd1380Figure.place(v, c[0] / BodyMap.WIDTH, c[1] / BodyMap.HEIGHT);
                assertTrue(at[0] > box[0] && at[0] < box[2] && at[1] > box[1] && at[1] < box[3], r.name);
                if (c[0] < BodyMap.WIDTH / 2f - 8f) assertTrue(at[0] < mid, r.name + " stays on the viewer's left");
                if (c[0] > BodyMap.WIDTH / 2f + 8f) assertTrue(at[0] > mid, r.name + " stays on the viewer's right");
            }
        }
    }

    @Test void aMarkLowOnTheForearmStaysLow() {
        BodyMap.Region fa = null;
        for (BodyMap.Region r : BodyMap.regions(BodyMap.FRONT)) if (r.name.equals("R forearm")) fa = r;
        float x = (fa.x0 + fa.x1) / 2f;
        float[] hi = Dd1380Figure.place(BodyMap.FRONT, x / BodyMap.WIDTH, (fa.y0 + 2f) / BodyMap.HEIGHT);
        float[] lo = Dd1380Figure.place(BodyMap.FRONT, x / BodyMap.WIDTH, (fa.y1 - 2f) / BodyMap.HEIGHT);
        assertTrue(lo[1] > hi[1] + 15f, "from near the elbow to near the wrist");
    }

    @Test void aMarkAThirdDownTheThighIsBelowTheGroin() {
        // The official front figure: groin at about y 350, middle of the knee at about 386.
        for (String name : new String[] { "R thigh", "L thigh" }) {
            BodyMap.Region t = null;
            for (BodyMap.Region r : BodyMap.regions(BodyMap.FRONT)) if (r.name.equals(name)) t = r;
            float y = t.y0 + (t.y1 - t.y0) / 3f;
            float[] s = t.span(y);
            float[] at = Dd1380Figure.place(BodyMap.FRONT, (s[0] + s[1]) / 2f / BodyMap.WIDTH, y / BodyMap.HEIGHT);
            assertTrue(at[1] > 350f && at[1] < 370f, name + " at " + at[1]);
        }
    }

    @Test void a4CentresTheCard() {
        assertEquals(0f, Dd1380Sheet.offsetX(false));
        assertEquals(81.5f, Dd1380Sheet.offsetX(true), 0.01f);
    }
}
