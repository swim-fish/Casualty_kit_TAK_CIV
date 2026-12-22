package io.github.vipersq.casualtykit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

/** Every field and check box of the DD1380, from the card to its place on the form. */
class Dd1380EveryFieldTest {
    private static final long T = Dd1380Test.T;

    /** The box each code ticks; the tables have none. */
    private static final Map<String, String> BOX = new TreeMap<>();
    static {
        String[] m = { Treatment.TQ_EXTREMITY, "tqExtremity", Treatment.TQ_JUNCTIONAL, "tqJunctional", Treatment.TQ_TRUNCAL, "tqTruncal",
                Treatment.DRESSING_HEMOSTATIC, "dressingHemostatic", Treatment.DRESSING_PRESSURE, "dressingPressure", "PACKING", "dressingOther",
                "INTACT", "airwayIntact", Treatment.NPA, "npa", Treatment.CRIC, "cric", Treatment.ET_TUBE, "etTube", Treatment.SGA, "sga",
                Treatment.O2, "o2", Treatment.NEEDLE_D, "needleD", Treatment.CHEST_TUBE, "chestTube", Treatment.CHEST_SEAL, "chestSeal",
                Treatment.COMBAT_PILL_PACK, "combatPillPack", Treatment.SPLINT, "splint", Treatment.HYPOTHERMIA_PREVENTION, "hypothermia",
                Treatment.EYE_SHIELD, "eyeShieldL eyeShieldR",
                Treatment.FLUID, "", Treatment.BLOOD, "", Treatment.TXA, "", Treatment.ANALGESIC, "", Treatment.ANTIBIOTIC, "" };
        for (int i = 0; i < m.length; i += 2) BOX.put(m[i], m[i + 1]);
    }

    private static Dd1380.Options opts(String lang) {
        Dd1380.Options o = Dd1380Test.opts();
        o.lang = lang;
        o.responderLast4 = "9876";
        return o;
    }

    private static Dd1380.Form full() { return Dd1380.of(FullCard.make("CASKIT-TEST-FULL-0001", T), opts(Dd1380Text.EN)); }

    private static Dd1380.Form with(Object[] tx) {
        Casualty c = Dd1380SheetTest.empty();
        c.treatments.add(new Treatment(T, (Tccc.March) tx[0], (String) tx[1], (String) tx[2]));
        return Dd1380.of(c, opts(Dd1380Text.EN));
    }

    private static Set<String> ticked(Dd1380.Form f) throws Exception {
        Set<String> out = new TreeSet<>();
        for (Field x : Dd1380.Form.class.getFields()) if (x.getType() == boolean.class && x.getBoolean(f)) out.add(x.getName());
        return out;
    }

    @Test void theFullCardLeavesNoFieldEmpty() throws Exception {
        Dd1380.Form f = full();
        for (Field x : Dd1380.Form.class.getFields()) {
            if (Modifier.isStatic(x.getModifiers()) || x.getName().equals("cut") || x.getName().equals("continuation")) continue;
            Object v = x.get(f);
            assertNotNull(v, x.getName());
            if (v instanceof Boolean) assertTrue((Boolean) v, x.getName());
            if (v instanceof String) assertFalse(((String) v).isEmpty(), x.getName());
            if (v instanceof Collection) assertFalse(((Collection<?>) v).isEmpty(), x.getName());
            if (v instanceof Map) assertFalse(((Map<?, ?>) v).isEmpty(), x.getName());
        }
        assertEquals(Collections.emptyList(), f.cut);
        assertEquals(Collections.emptyList(), f.continuation);
    }

    @Test void theFullCardIsWrittenInItsFields() {
        Dd1380.Form f = full();
        assertEquals("TF1234", f.battleRoster); assertEquals(Dd1380.Evac.PRIORITY, f.evac);
        assertEquals("TEST, FULL", f.name); assertEquals("1234", f.last4); assertEquals("F", f.sex);
        assertEquals("13-DEC-26", f.date); assertEquals("1128Z", f.time);
        assertEquals("TW MIL", f.service); assertEquals("2 PLT", f.unit); assertEquals("Latex", f.allergies);
        assertEquals(java.util.EnumSet.allOf(Tccc.Mechanism.class), f.mechanisms);
        assertEquals("Crush", f.mechanismOther);
        assertEquals(5, f.marks.size());
        List<String> labels = new ArrayList<>();
        for (Dd1380.Mark m : f.marks) labels.add(m.view + " " + m.label);
        assertEquals(Arrays.asList("FRONT ", "FRONT 7%", "FRONT 6%", "BACK 3.5%", "BACK 6%"), labels);
        assertEquals(java.util.EnumSet.allOf(Dd1380.Limb.class), f.tourniquets.keySet());
        for (Dd1380.Tq t : f.tourniquets.values()) { assertEquals("CAT", t.type); assertEquals("1129", t.time); }
        assertEquals(4, f.vitals.size());
        for (int i = 0; i < 4; i++) {
            Dd1380.VitalsColumn v = f.vitals.get(i);
            assertEquals(Arrays.asList("11" + (29 + i), "" + (121 + i), (91 + i) + "/" + (61 + i), "" + (21 + i), "" + (95 + i), "AVPU".substring(i, i + 1), "" + (3 + i)),
                    Arrays.asList(v.time, v.pulse, v.bp, v.rr, v.spo2, v.avpu, v.pain));
        }
        assertEquals("CAT", f.tqType); assertEquals("Gauze; OLAES; PACKING groin", f.dressingType);
        assertEquals("28 Fr; 6.0; 7.5; i-gel", f.airwayType); assertEquals("15 L; 14 G; 32 Fr; vented", f.breathingType);
        Dd1380Test.row(f.fluids.get(0), "Hextend", "500 ml", "IV", "1132"); Dd1380Test.row(f.fluids.get(1), "SALINE", "250 ml", "IO", "1132");
        Dd1380Test.row(f.blood.get(0), "Whole blood", "1 u", "IO", "1132");
        Dd1380Test.row(f.analgesics.get(0), "Ketamine", "50 mg", "IM", "1133"); Dd1380Test.row(f.antibiotics.get(0), "Moxifloxacin", "400 mg", "PO", "1133");
        Dd1380Test.row(f.otherMeds.get(0), "TXA", "2 g", "IV", "1132"); Dd1380Test.row(f.otherMeds.get(1), "ONDANSETRON", "4 mg", "IV", "1133");
        assertEquals("HPMK; SAM", f.otherType);
        assertEquals(Arrays.asList("Blood type: AB-", "Test notes", "Injury: Laceration Scalp"), f.notes.subList(0, 3));
        assertEquals("TEST-MEDIC", f.responderName); assertEquals("9876", f.responderLast4);
    }

    @Test void eachTreatmentTicksItsOwnBoxAndNoOther() throws Exception {
        for (Field x : Treatment.class.getFields())
            if (Modifier.isStatic(x.getModifiers()) && x.getType() == String.class)
                assertTrue(BOX.containsKey(x.get(null)), "a code without an entry here: " + x.getName());
        Set<String> given = new HashSet<>();
        for (Object[] tx : FullCard.TREATMENTS) {
            given.add((String) tx[1]);
            String want = BOX.getOrDefault(tx[1], "");
            assertEquals(want, String.join(" ", ticked(with(tx))), tx[1] + " " + tx[2]);
        }
        assertTrue(given.containsAll(BOX.keySet()), "the full card has every code");
    }

    @Test void aTreatmentInATableGoesToItsOwn() {
        String[][] tables = { { Treatment.FLUID, "fluids" }, { Treatment.BLOOD, "blood" }, { Treatment.ANALGESIC, "analgesics" },
                { Treatment.ANTIBIOTIC, "antibiotics" }, { Treatment.TXA, "otherMeds" }, { "SALINE", "fluids" }, { "ONDANSETRON", "otherMeds" } };
        for (String[] t : tables)
            for (Object[] tx : FullCard.TREATMENTS) {
                if (!tx[1].equals(t[0])) continue;
                Dd1380.Form f = with(tx);
                Map<String, Integer> rows = new HashMap<>();
                rows.put("fluids", f.fluids.size()); rows.put("blood", f.blood.size()); rows.put("analgesics", f.analgesics.size());
                rows.put("antibiotics", f.antibiotics.size()); rows.put("otherMeds", f.otherMeds.size());
                for (Map.Entry<String, Integer> r : rows.entrySet()) assertEquals(r.getKey().equals(t[1]) ? 1 : 0, r.getValue(), t[0] + " in " + r.getKey());
            }
    }

    @Test void eyeShieldsAreForTheEyeNamed() throws Exception {
        String[][] eyes = { { "R", "eyeShieldR" }, { "L", "eyeShieldL" }, { "right eye", "eyeShieldR" }, { "Left", "eyeShieldL" }, { "bilateral", "eyeShieldL eyeShieldR" } };
        for (String[] e : eyes)
            assertEquals(e[1], String.join(" ", ticked(with(new Object[] { Tccc.March.OTHER, Treatment.EYE_SHIELD, e[0] }))), e[0]);
        Dd1380.Form f = with(new Object[] { Tccc.March.OTHER, Treatment.EYE_SHIELD, "" });
        assertTrue(ticked(f).isEmpty(), "no eye is guessed");
        assertTrue(f.otherType.toUpperCase().contains("EYE SHIELD"), f.otherType);
    }

    @Test void everyPrecedenceHasItsBox() {
        Dd1380.Evac[] want = { Dd1380.Evac.URGENT, Dd1380.Evac.URGENT, Dd1380.Evac.PRIORITY, Dd1380.Evac.ROUTINE, Dd1380.Evac.ROUTINE };
        for (Tccc.Precedence p : Tccc.Precedence.values()) assertEquals(want[p.ordinal()], Dd1380.evac(p), p.name());
    }

    // ------------------------------------------------------------------ on the form

    /** The check boxes ticked on a page, by their centre; ticks of the plain card left out. */
    private static List<float[]> ticks(Dd1380.Form f, int page) {
        BufferedImage img = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        Dd1380SheetTest.AwtPainter metrics = new Dd1380SheetTest.AwtPainter(img.createGraphics());
        List<float[]> lines = new ArrayList<>(), out = new ArrayList<>();
        new Dd1380Sheet(f, metrics).draw(page, new Dd1380SheetTest.AwtPainter(img.createGraphics()) {
            @Override public void background(String s, float a, float b, float c, float d) {}
            @Override public void line(float x0, float y0, float x1, float y1, float w, int argb) {
                if (argb == Dd1380Sheet.INK) lines.add(new float[] { (x0 + x1) / 2, (y0 + y1) / 2 });
            }
        });
        for (int i = 0; i < lines.size(); i += 2) {
            assertArrayEquals(lines.get(i), lines.get(i + 1), 0.01f, "the two strokes of an X");
            out.add(lines.get(i));
        }
        return out;
    }

    /** A printed box is around the point: its frame above and to the left, blank inside. */
    private static void assertBox(BufferedImage form, float[] at, String what) {
        float k = 300f / 72f, x = (at[0] - 24f) * k, y = (at[1] - 42f) * k;
        boolean left = false, right = false, top = false, bottom = false;
        for (float d = 3f; d <= 6f; d += 0.2f) {
            left |= Dd1380SheetTest.dark(form, x - d * k, y); right |= Dd1380SheetTest.dark(form, x + d * k, y);
            top |= Dd1380SheetTest.dark(form, x, y - d * k); bottom |= Dd1380SheetTest.dark(form, x, y + d * k);
        }
        assertTrue(left && right && top && bottom, what + " is on a printed box");
        assertFalse(Dd1380SheetTest.dark(form, x, y), what + " is in a blank box");
    }

    @Test void everyTickIsInAPrintedBoxOfItsOwnInBothLanguages() throws Exception {
        for (String lang : new String[] { Dd1380Text.EN, Dd1380Text.ZH_TW }) {
            String dir = lang.equals(Dd1380Text.EN) ? "" : lang + "/";
            BufferedImage[] form = { ImageIO.read(new File(Dd1380SheetTest.ASSETS, dir + "front.png")), ImageIO.read(new File(Dd1380SheetTest.ASSETS, dir + "back.png")) };
            Map<String, Dd1380.Form> forms = new TreeMap<>();
            for (Object[] tx : FullCard.TREATMENTS)
                if (!BOX.getOrDefault(tx[1], "").isEmpty() && !tx[1].equals(Treatment.EYE_SHIELD)) forms.put("1 " + tx[1], with(tx));
            for (String eye : new String[] { "R", "L" }) forms.put("1 eye shield " + eye, with(new Object[] { Tccc.March.OTHER, Treatment.EYE_SHIELD, eye }));
            for (Tccc.Mechanism m : Tccc.Mechanism.values()) {
                Casualty c = Dd1380SheetTest.empty();
                c.mechanisms.add(m);
                forms.put("0 " + m, Dd1380.of(c, opts(lang)));
            }
            for (String sex : new String[] { Casualty.MALE, Casualty.FEMALE }) {
                Casualty c = Dd1380SheetTest.empty();
                c.sex = sex;
                forms.put("0 sex " + sex, Dd1380.of(c, opts(lang)));
            }
            Set<String> taken = new HashSet<>();
            for (Map.Entry<String, Dd1380.Form> e : forms.entrySet()) {
                e.getValue().text = Dd1380Text.of(lang);
                e.getValue().evac = null; // on both sides, looked at below
                int page = e.getKey().charAt(0) - '0';
                List<float[]> at = ticks(e.getValue(), page);
                boolean eye = e.getKey().contains("eye");
                assertEquals(eye ? 2 : 1, at.size(), lang + " " + e.getKey());
                assertTrue(ticks(e.getValue(), 1 - page).isEmpty(), lang + " " + e.getKey() + " on the other side");
                for (float[] t : at) assertBox(form[page], t, lang + " " + e.getKey());
                float[] own = at.get(at.size() - 1);
                assertTrue(taken.add(page + " " + own[0] + " " + own[1]), lang + " " + e.getKey() + " has a box of its own");
            }
            for (int page = 0; page < 2; page++)
                for (Dd1380.Evac v : Dd1380.Evac.values()) {
                    Dd1380.Form f = Dd1380.of(Dd1380SheetTest.empty(), opts(lang));
                    f.evac = v;
                    List<float[]> at = ticks(f, page);
                    assertEquals(1, at.size(), lang + " " + v);
                    assertBox(form[page], at.get(0), lang + " " + v + " side " + page);
                    assertTrue(taken.add(page + " " + at.get(0)[0] + " " + at.get(0)[1]), lang + " " + v);
                }
        }
    }

    private static List<String> values(Dd1380Sheet s, int page) {
        List<String> out = new ArrayList<>();
        s.draw(page, new Dd1380SheetTest.AwtPainter(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics()) {
            @Override public void background(String side, float a, float b, float c, float d) {}
            @Override public void text(String t, float x, float y, float size, boolean bold, int argb) { if (argb == Dd1380Sheet.INK) out.add(t); }
        });
        return out;
    }

    @Test void theFullCardIsDrawnWholeInBothLanguages() throws Exception {
        for (String lang : new String[] { Dd1380Text.EN, Dd1380Text.ZH_TW }) {
            Casualty c = FullCard.make("CASKIT-TEST-FULL-0001", T);
            Dd1380.Form f = Dd1380.of(c, opts(lang));
            Dd1380Sheet s = new Dd1380Sheet(f, new Dd1380SheetTest.AwtPainter(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics()));
            assertEquals(2, s.pageCount(), "no value is cut");
            List<String> front = values(s, 0), back = values(s, 1);
            for (String v : new String[] { "TF1234", "TEST, FULL", "1234", "TW MIL", "2 PLT", "Latex", "Crush", "CAT", "121", "94", "64", "24", "98", "U", "6" })
                assertTrue(front.contains(v), lang + " front: " + v);
            for (String v : new String[] { "TF1234", "CAT", f.dressingType, f.airwayType, f.breathingType, "Hextend", "500 ml", "SALINE", "Whole blood", "1 u",
                    "Ketamine", "Moxifloxacin", "PO", "TXA", "ONDANSETRON", f.otherType, "TEST-MEDIC", "9876" })
                assertTrue(back.contains(v), lang + " back: " + v);
            new Dd1380SheetTest().write("every-field" + (lang.equals(Dd1380Text.EN) ? "" : "-zh"), s);
        }
    }
}
