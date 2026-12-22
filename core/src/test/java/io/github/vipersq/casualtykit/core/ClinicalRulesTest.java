package io.github.vipersq.casualtykit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;
import io.github.vipersq.casualtykit.core.crdt.CardCot;
import io.github.vipersq.casualtykit.core.crdt.Entry;

/**
 * What the plugin concludes from clinical values: alerts, status, precedence and burned area.
 *
 * The tables at the top are the rules as they were last approved. When a rule is revised, change
 * its row here together with the code: a test that fails without a row having been changed means
 * the conclusion drawn from some value changed unintentionally.
 */
class ClinicalRulesTest {
    /** Vital sign, lowest and highest value without an alert (null: no limit on that side), highest value the form takes. */
    private static final Object[][] LIMITS = {
        { "HR", 50, 120, 300 }, { "SBP", 90, null, 300 }, { "DBP", null, null, 250 },
        { "RR", 10, 30, 99 }, { "SpO2", 90, null, 100 }, { "Pain", null, null, 10 } };

    /** Precedence, its letter on line 3 of the 9-line, and the box ticked under EVAC on the DD1380. */
    private static final String[][] PRECEDENCES = { { "URGENT", "A", "URGENT" }, { "URGENT_SURGICAL", "B", "URGENT" },
        { "PRIORITY", "C", "PRIORITY" }, { "ROUTINE", "D", "ROUTINE" }, { "CONVENIENCE", "E", "ROUTINE" } };

    /** Adult share of the body per region of the diagram, in percent; arms and legs per side. */
    private static final Object[][] REGIONS = { { "Head", 3.5 }, { "Neck", 1.0 }, { "Chest", 7.0 }, { "Abdomen", 6.0 }, { "Pelvis", 1.0 },
        { "Head (back)", 3.5 }, { "Neck (back)", 1.0 }, { "Upper back", 7.0 }, { "Lower back", 6.0 }, { "Buttocks", 5.0 },
        { "upper arm", 2.0 }, { "forearm", 1.5 }, { "hand", 1.25 }, { "thigh", 4.75 }, { "lower leg", 3.5 }, { "foot", 1.75 } };

    private static final VitalsAlerts ALERTS = new VitalsAlerts();

    private static List<String> of(Vitals v) { return ALERTS.check(v); }

    private static Vitals one(String sign, int v) {
        Vitals x = new Vitals(1);
        switch (sign) {
            case "HR": x.pulse = v; break;
            case "SBP": x.systolic = v; break;
            case "DBP": x.diastolic = v; break;
            case "RR": x.respRate = v; break;
            case "SpO2": x.spo2 = v; break;
            default: x.pain = v;
        }
        return x;
    }

    private static List<String> expected(Object[] rule, int v) {
        if (rule[1] != null && v < (Integer) rule[1]) return Collections.singletonList(rule[0] + " low " + v);
        if (rule[2] != null && v > (Integer) rule[2]) return Collections.singletonList(rule[0] + " high " + v);
        return Collections.emptyList();
    }

    @Test void everyValueTheFormTakesIsJudgedByTheTable() {
        for (Object[] rule : LIMITS)
            for (int v = 0; v <= (Integer) rule[3]; v++) assertEquals(expected(rule, v), of(one((String) rule[0], v)), rule[0] + " " + v);
    }

    /** Written out, so that a slip in {@link #expected} cannot hide one in the code. */
    @Test void aValueAtItsLimitRaisesNoAlertAndOneBeyondItDoes() {
        assertEquals(Collections.emptyList(), of(new Vitals(1).pulse(50).bp(90, 60).rr(10).spo2(90)));
        assertEquals(Collections.emptyList(), of(new Vitals(1).pulse(120).bp(300, 250).rr(30).spo2(100)));
        assertEquals(Arrays.asList("HR low 49", "SBP low 89", "RR low 9", "SpO2 low 89"), of(new Vitals(1).pulse(49).bp(89, 60).rr(9).spo2(89)));
        assertEquals(Arrays.asList("HR high 121", "RR high 31"), of(new Vitals(1).pulse(121).rr(31)));
        assertEquals(Arrays.asList("HR low 0", "SBP low 0", "RR low 0", "SpO2 low 0"), of(new Vitals(1).pulse(0).bp(0, 0).rr(0).spo2(0)),
                "zero is a reading, not one that is missing");
    }

    /** The form refuses these, but a card from another device or program can hold them. */
    @Test void impossibleValuesFallOnTheirSideOfTheLimit() {
        for (Object[] rule : LIMITS)
            for (int v : new int[] { Integer.MIN_VALUE, -1, (Integer) rule[3] + 1, Integer.MAX_VALUE })
                assertEquals(expected(rule, v), of(one((String) rule[0], v)), rule[0] + " " + v);
    }

    @Test void whatWasNotTakenIsNotJudged() {
        assertEquals(Collections.emptyList(), of(null));
        assertEquals(Collections.emptyList(), of(new Vitals(1)));
        Vitals sys = new Vitals(1), dia = new Vitals(1);
        sys.systolic = 80; dia.diastolic = 20;
        assertEquals(Arrays.asList("SBP low 80"), of(sys), "without a diastolic value");
        assertEquals(Collections.emptyList(), of(dia), "a diastolic value has no limit");
        assertEquals(Collections.emptyList(), of(new Vitals(1).bp(90, 200)), "the two of a pressure are not compared");
    }

    /** Text that is no whole number in a received card is a value not taken, and raises nothing. */
    @Test void receivedTextThatIsNoNumberIsNotTaken() {
        for (String bad : new String[] { "", "abc", "NaN", "12.5", "2147483648", "1e3" }) {
            Card card = new Card("CASKIT-TEST-0001");
            card.observe(Entry.VITALS, 1000, Card.attrs("pulse", bad, "sys", bad, "dia", bad, "rr", bad, "spo2", bad, "pain", bad, "avpu", "X"));
            Vitals v = CardBridge.project(card).vitals.get(0);
            assertEquals("", v.summary(), bad);
            assertNull(v.avpu);
            assertEquals(Collections.emptyList(), of(v), bad);
        }
    }

    /** Each half of a blood pressure shows without the other. */
    @Test void oneHalfOfABloodPressureIsAReading() {
        assertEquals("BP -/60", one("DBP", 60).summary());
        assertEquals("BP 80/-", one("SBP", 80).summary());
        assertEquals("BP 0/0", new Vitals(1).bp(0, 0).summary());
        assertEquals("", new Vitals(1).summary());
    }

    /** An area that is no number is one not given; the rest of the card is read, shown and sent on. */
    @Test void receivedAreasThatAreNoNumberAreNotGiven() {
        String[][] areas = { { "NaN", "-1" }, { "Infinity", "-1" }, { "-Infinity", "-1" }, { "1e999", "-1" }, { "abc", "-1" }, { "", "-1" },
            { "0", "0" }, { "100", "100" }, { "100.01", "100" }, { "1e300", "100" } };
        for (String[] a : areas) {
            double want = Double.parseDouble(a[1]);
            Card card = new Card("CASKIT-TEST-0001");
            card.observeField(CardBridge.NAME, 1000, "TEST, AREA");
            card.observe(Entry.BURN, 1000, Card.attrs("loc", "Chest", "pct", a[0], "depth", "FULL"));
            card.observe(Entry.ASSESS, 1000, Card.attrs("what", Card.WHAT_TBSA, "v", a[0]));
            Casualty c = CardBridge.project(CardCot.fromCot(CardCot.toCot(card, 2000, 1000)));
            assertEquals("TEST, AREA", c.name, a[0]);
            assertEquals(want, c.injuries.get(0).burnPct, 1e-9, a[0]);
            assertEquals(Tccc.BurnDepth.FULL, c.injuries.get(0).burnDepth, a[0]);
            assertEquals(want, c.tbsaEstimate, 1e-9, a[0]);
            assertEquals(Math.max(0, want), Burns.of(c).tbsa(), 1e-9, a[0]);
            // Saving another field writes nothing about the burn.
            Card edited = CardCot.fromCot(CardCot.toCot(card, 2000, 1000));
            c.name = "TEST, EDITED";
            CardBridge.applyEdit(edited, card, c, "TEST-DEVICE-A", "MEDIC-A", 3000);
            assertEquals("TEST, EDITED", CardBridge.project(edited).name, a[0]);
            assertEquals(card.live(Entry.BURN).get(0).id(), edited.live(Entry.BURN).get(0).id(), a[0]);
        }
    }

    @Test void onlyPainAndUnresponsiveRaiseAnAlertOfAvpu() {
        String[] want = { "", "", "AVPU P", "AVPU U" };
        for (Tccc.Avpu a : Tccc.Avpu.values())
            assertEquals(want[a.ordinal()], String.join(",", of(new Vitals(1).avpu(a))), a.name());
        assertEquals(Collections.emptyList(), of(new Vitals(1).pain(10)), "pain has no limit");
    }

    @Test void anAlertComesOnceUntilItIsOverAndForTheOtherSide() {
        Vitals high = new Vitals(1).pulse(130), higher = new Vitals(2).pulse(140), fine = new Vitals(3).pulse(80), low = new Vitals(4).pulse(40);
        assertEquals(Arrays.asList("HR high 130"), ALERTS.newAlerts(null, high));
        assertEquals(Collections.emptyList(), ALERTS.newAlerts(high, higher));
        assertEquals(Arrays.asList("HR high 130"), ALERTS.newAlerts(fine, high), "again after it was over");
        assertEquals(Arrays.asList("HR low 40"), ALERTS.newAlerts(high, low));
        assertEquals(Arrays.asList("AVPU U"), ALERTS.newAlerts(new Vitals(1).avpu(Tccc.Avpu.PAIN), new Vitals(2).avpu(Tccc.Avpu.UNRESPONSIVE)));
        // Around the limit itself.
        assertEquals(Arrays.asList("HR high 121"), ALERTS.newAlerts(new Vitals(1).pulse(120), new Vitals(2).pulse(121)));
        assertEquals(Collections.emptyList(), ALERTS.newAlerts(new Vitals(1).pulse(121), new Vitals(2).pulse(122)));
        assertEquals(Collections.emptyList(), ALERTS.newAlerts(new Vitals(1).pulse(121), new Vitals(2).pulse(120)));
        // A sign left out of a reading ends its alert, so the next one is new.
        assertEquals(Arrays.asList("HR high 130"), ALERTS.newAlerts(new Vitals(1).spo2(98), high));
        assertEquals(Arrays.asList("SpO2 low 80"), ALERTS.newAlerts(high, new Vitals(2).pulse(130).spo2(80)), "only the one that is new");
    }

    @Test void everyStatusIsOpenClosedOrDead() {
        String[] want = { "open", "open", "closed", "closed", "dead", "dead" };
        for (Tccc.Status s : Tccc.Status.values())
            assertEquals(want[s.ordinal()], s.isDead() ? "dead" : s.isOpen() ? "open" : "closed", s.name());
    }

    @Test void everyPrecedenceHasItsLetterItsBoxAndItsPlace() {
        assertEquals(PRECEDENCES.length, Tccc.Precedence.values().length);
        for (int i = 0; i < PRECEDENCES.length; i++) {
            Tccc.Precedence p = Tccc.Precedence.values()[i]; // the table is in order of urgency
            assertEquals(PRECEDENCES[i][0], p.name());
            assertEquals(PRECEDENCES[i][1], String.valueOf(p.letter));
            assertEquals(PRECEDENCES[i][2], Dd1380.evac(p).name());
        }
    }

    private static Casualty casualty(Tccc.Status s, Tccc.Precedence p, Tccc.PatientType t, Tccc.Nationality n) {
        Casualty c = new Casualty();
        c.uid = "CASKIT-TEST-" + s + p + t + n;
        c.status = s; c.precedence = p; c.patientType = t; c.nationality = n;
        return c;
    }

    @Test void aRequestCountsOnlyThoseOnSceneAndEachOnce() {
        List<Casualty> all = new ArrayList<>();
        for (Tccc.Status s : Tccc.Status.values()) for (Tccc.Precedence p : Tccc.Precedence.values())
            for (Tccc.PatientType t : Tccc.PatientType.values()) for (Tccc.Nationality n : Tccc.Nationality.values()) all.add(casualty(s, p, t, n));
        NineLine n = NineLine.fromCasualties("TEST", all, 0, 0);
        int open = 2; // on scene, and evacuation requested
        for (int count : n.precedence) assertEquals(open * 2 * 6, count);
        for (int count : n.nationality) assertEquals(open * 2 * 5, count);
        assertEquals(open * 5 * 6, n.litter);
        assertEquals(open * 5 * 6, n.ambulatory);
        assertEquals(n.total(), n.casualtyUids.size());
        assertEquals(0, NineLine.fromCasualties("TEST", Collections.<Casualty>emptyList(), 0, 0).total());
    }

    @Test void theMostUrgentIsOfThoseOnScene() {
        CasualtyStore store = new CasualtyStore();
        assertNull(store.mostUrgentOpen());
        Tccc.Nationality mil = Tccc.Nationality.NONUS_MILITARY;
        for (Tccc.Status s : new Tccc.Status[] { Tccc.Status.EVACUATED, Tccc.Status.RETURNED_TO_DUTY, Tccc.Status.DECEASED, Tccc.Status.KIA })
            store.putLocal(casualty(s, Tccc.Precedence.URGENT, Tccc.PatientType.LITTER, mil));
        assertNull(store.mostUrgentOpen(), "nobody is on scene");
        for (int i = Tccc.Precedence.values().length - 1; i >= 0; i--) {
            Tccc.Precedence p = Tccc.Precedence.values()[i];
            store.putLocal(casualty(i % 2 == 0 ? Tccc.Status.ACTIVE : Tccc.Status.EVAC_REQUESTED, p, Tccc.PatientType.LITTER, mil));
            assertEquals(p, store.mostUrgentOpen());
            assertEquals(p, store.sorted().get(0).precedence);
        }
        assertTrue(store.sorted().get(store.size() - 1).status.isDead(), "the dead are last, whatever their precedence");
    }

    @Test void burnedAreaIsOfTheDepthsThatCountAndNeverOver100() {
        Casualty c = new Casualty();
        String[] where = { "Chest", "Abdomen", "Upper back", "Lower back" };
        Tccc.BurnDepth[] depth = { Tccc.BurnDepth.SUPERFICIAL, Tccc.BurnDepth.PARTIAL, Tccc.BurnDepth.FULL, null };
        double[] pct = { 7, 6, 3.5, 6 };
        for (int i = 0; i < 4; i++) {
            Injury b = new Injury(where[i], Burns.TYPE);
            b.burnPct = pct[i]; b.burnDepth = depth[i];
            c.injuries.add(b);
        }
        Burns.Total t = Burns.of(c);
        assertEquals(15.5, t.tbsa(), 1e-9, "superficial burns are left out");
        assertEquals(7, t.superficial, 1e-9);
        assertEquals("Burns 15.5% TBSA adult (PT 6, FT 3.5, depth UNK 6)", Burns.summary(c));
        c.tbsaEstimate = 40;
        assertEquals("Burns 40% TBSA adult est (PT 6, FT 3.5, depth UNK 6)", Burns.summary(c));
        c.tbsaEstimate = 0;
        assertEquals(0, Burns.of(c).tbsa(), 1e-9, "an estimate of none is an estimate");
        c.tbsaEstimate = 250;
        assertEquals(100, Burns.of(c).tbsa(), 1e-9);
        c.tbsaEstimate = -1;
        for (int i = 0; i < 20; i++) { Injury b = new Injury("Site " + i, Burns.TYPE); b.burnPct = 9; b.burnDepth = Tccc.BurnDepth.FULL; c.injuries.add(b); }
        assertEquals(100, Burns.of(c).tbsa(), 1e-9);
    }

    private static Casualty burned(double pct, Tccc.BurnDepth d) {
        Casualty c = new Casualty();
        Injury b = new Injury("Chest", Burns.TYPE);
        b.burnPct = pct; b.burnDepth = d;
        c.injuries.add(b);
        return c;
    }

    @Test void theTotalAtItsEnds() {
        double[][] entered = { { -1, 7 }, { -0.01, 7 }, { 0, 0 }, { 0.01, 0.01 }, { 99.99, 99.99 }, { 100, 100 }, { 100.01, 100 } };
        for (double[] e : entered) {
            Casualty c = burned(7, Tccc.BurnDepth.FULL);
            c.tbsaEstimate = e[0];
            assertEquals(e[1], Burns.of(c).tbsa(), 1e-9, "entered " + e[0]);
        }
        assertEquals("", Burns.summary(new Casualty()), "nothing marked");
        assertEquals("", Burns.summary(burned(-1, Tccc.BurnDepth.FULL)), "a burn without an area");
        assertEquals("", Burns.summary(burned(0, Tccc.BurnDepth.FULL)));
        assertEquals("Burns 0% TBSA adult", Burns.summary(burned(7, Tccc.BurnDepth.SUPERFICIAL)), "only reddened skin");
        assertEquals(100, Burns.of(burned(150, Tccc.BurnDepth.FULL)).tbsa(), 1e-9, "more than there is, from another device");
    }

    /** Each depth met by each brush: a depth is raised or kept, never lowered. */
    @Test void aBrushNeverLowersADepth() {
        Tccc.BurnDepth[] order = { null, Tccc.BurnDepth.SUPERFICIAL, Tccc.BurnDepth.PARTIAL, Tccc.BurnDepth.FULL };
        BodyMap.Region chest = null;
        for (BodyMap.Region r : BodyMap.regions(BodyMap.FRONT)) if (r.name.equals("Chest")) chest = r;
        for (int was = 0; was < 4; was++) for (int brush = 0; brush < 4; brush++) {
            Casualty c = burned(3.5, order[was]);
            BurnBrush.tap(c, BodyMap.FRONT, chest, 0.5f, 0.3f, BurnBrush.Brush.of(order[brush]), BurnBrush.Scope.REGION);
            String what = order[was] + " tapped with " + order[brush];
            if (was == brush) { assertTrue(c.injuries.isEmpty(), what + ": half, then none"); continue; }
            assertEquals(order[Math.max(was, brush)], c.injuries.get(0).burnDepth, what);
            assertEquals(3.5, c.injuries.get(0).burnPct, 1e-9, what);
        }
    }

    @Test void everyRegionHasItsShareAndTheyMake100() {
        double sum = 0;
        int regions = 0;
        for (Object[] r : REGIONS) {
            String name = (String) r[0];
            double share = (Double) r[1];
            if (Character.isUpperCase(name.charAt(0))) { assertEquals(share, Burns.regionMax(name), 1e-9, name); sum += share; regions++; continue; }
            for (String side : new String[] { "R ", "L " }) for (String view : new String[] { "", " (back)" }) {
                assertEquals(share, Burns.regionMax(side + name + view), 1e-9, side + name + view);
                sum += share; regions++;
            }
        }
        assertEquals(100, sum, 1e-9);
        assertEquals(BodyMap.regions(BodyMap.FRONT).size() + BodyMap.regions(BodyMap.BACK).size(), regions, "each region of the diagram is in the table");
        assertTrue(Double.isNaN(Burns.regionMax("Scalp")));
        assertTrue(Double.isNaN(Burns.regionMax("")));
        assertTrue(Double.isNaN(Burns.regionMax(null)));
    }

    @Test void aBurnIsNeverLargerThanItsRegionNorSmallerThanNone() {
        for (String view : new String[] { BodyMap.FRONT, BodyMap.BACK })
            for (BodyMap.Region r : BodyMap.regions(view)) {
                double max = Burns.regionMax(r.name);
                assertEquals(max, Burns.clamp(r.name, 99), 1e-9, r.name);
                assertEquals(0, Burns.clamp(r.name, -5), 1e-9, r.name);
                assertEquals(max / 2, Burns.clamp(r.name, max / 2), 1e-9, r.name);
                assertEquals(max, Burns.clamp(r.name, max), 1e-9, r.name);
                assertEquals(max, Burns.clamp(r.name, max + 0.01), 1e-9, r.name);
                assertEquals(max - 0.01, Burns.clamp(r.name, max - 0.01), 1e-9, r.name);
            }
        assertEquals(100, Burns.clamp("somewhere else", 180), 1e-9);
    }
}
