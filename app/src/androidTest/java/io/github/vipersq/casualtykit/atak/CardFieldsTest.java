package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import io.github.vipersq.casualtykit.core.BodyMap;
import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.FullCard;
import io.github.vipersq.casualtykit.core.Injury;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Treatment;
import io.github.vipersq.casualtykit.core.Vitals;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;

/** Every field of the casualty card: entered on the screen, saved, and shown again when the card is opened. */
@RunWith(InPlugin.class)
public class CardFieldsTest {
    private static final String UID = Live.PREFIX + "FIELDS-0001", ROSTER = "TF1234";
    /** In the order of R.array.tx_code_labels. */
    private static final List<String> CODES = Arrays.asList(Treatment.TQ_EXTREMITY, Treatment.TQ_JUNCTIONAL, Treatment.TQ_TRUNCAL,
            Treatment.DRESSING_HEMOSTATIC, Treatment.DRESSING_PRESSURE, Treatment.NPA, Treatment.CRIC, Treatment.ET_TUBE, Treatment.SGA,
            Treatment.O2, Treatment.NEEDLE_D, Treatment.CHEST_TUBE, Treatment.CHEST_SEAL, Treatment.FLUID, Treatment.BLOOD, Treatment.TXA,
            Treatment.HYPOTHERMIA_PREVENTION, Treatment.EYE_SHIELD, Treatment.SPLINT, Treatment.ANALGESIC, Treatment.ANTIBIOTIC, Treatment.COMBAT_PILL_PACK);
    private String made;

    @Before public void start() throws Exception { Live.begin(); }

    @After public void clean() throws Exception {
        Live.end();
        if (made != null) Live.forget(made);
    }

    @Test public void aNewCardIsSavedWithAllThatWasEntered() throws Exception {
        made = Live.newForm();
        Live.type(R.string.hint_roster, Live.NEW_ROSTER);
        Live.type(R.string.hint_name, Live.NEW_NAME);
        Live.type(R.string.hint_unit, "3 PLT");
        Live.type(R.string.hint_allergies, "Penicillin");
        Live.type(R.string.hint_incident, "TEST-EX");
        Live.tap(Button.class, Live.is("▼"), "the blood types");
        Live.tap(Button.class, Live.is("AB-"), "AB-");
        assertEquals("AB-", Live.typed(R.string.hint_blood));
        Live.pick(R.string.label_sex, R.array.sex_labels, 2);
        Live.pickPrecedence(Tccc.Precedence.URGENT_SURGICAL);
        Live.pick(R.string.label_type, R.array.patient_type_labels, Tccc.PatientType.LITTER.ordinal());
        Live.pick(R.string.label_nationality, R.array.nationality_choice_labels, 0);
        Live.pick(R.string.label_status, R.array.status_labels, Tccc.Status.EVACUATED.ordinal());

        for (Tccc.Mechanism m : Tccc.Mechanism.values()) mechanism(m);
        mechanism(Tccc.Mechanism.RPG); // and off again
        Live.type(R.string.hint_moi_other, "Building collapse");
        Live.tap(R.string.unknown_short);
        Live.waitText(InAtak.texts(R.string.time_of_injury_unknown));
        long now = System.currentTimeMillis();
        Live.tap(R.string.now);
        Live.tap(R.string.minus_5_min);
        Live.tap(R.string.minus_5_min);
        Live.tap(R.string.plus_5_min);

        Live.tap(R.string.mode_all_injuries);
        Live.touch(BodyMap.FRONT, "L thigh", false);
        Live.pick(InAtak.item(R.array.injury_type_labels, 0));
        Live.touch(BodyMap.BACK, "Upper back", false);
        Live.pick(InAtak.texts(R.string.other_ellipsis));
        Live.type(R.string.hint_injury_type, "Bite");
        Live.tap(R.string.add);
        Live.tap(R.string.add_injury_without_diagram);
        Live.type(R.string.hint_injury_location, "Scalp");
        Live.type(R.string.hint_injury_type_example, "Laceration");
        Live.tap(R.string.add);

        vitals("88", "18", "124", "81", "97", "4", 2);
        Live.type(R.string.hint_notes, "Test notes, line 1\nline 2");
        Live.type(R.string.hint_first_responder, "TEST-MEDIC");
        Live.tap(R.string.save_only);
        InAtak.waitFor("the card in the database", 15, () -> Live.stored(made) != null && Live.draft(made) == null);

        for (Card card : new Card[] { Live.card(made), Live.stored(made) }) {
            Casualty c = CardBridge.project(card);
            assertEquals(Live.NEW_ROSTER, c.rosterId); assertEquals(Live.NEW_NAME, c.name); assertEquals("3 PLT", c.unit);
            assertEquals("Penicillin", c.allergies); assertEquals("AB-", c.bloodType); assertEquals("F", c.sex); assertEquals("TEST-EX", c.incident);
            assertEquals(Tccc.Precedence.URGENT_SURGICAL, c.precedence); assertEquals(Tccc.PatientType.LITTER, c.patientType);
            assertEquals(Tccc.Nationality.NONUS_MILITARY, c.nationality); assertEquals("TW", c.country);
            assertEquals(Tccc.Status.EVACUATED, c.status);
            assertEquals(EnumSet.complementOf(EnumSet.of(Tccc.Mechanism.RPG)), c.mechanisms);
            assertEquals("Building collapse", c.mechanismOther);
            assertEquals("5 minutes before NOW was pressed", now - 300000, c.timeOfInjury, 20000);
            assertEquals(3, c.injuries.size());
            injury(c, "L thigh", "GSW", BodyMap.FRONT); injury(c, "Upper back", "Bite", BodyMap.BACK); injury(c, "Scalp", "Laceration", "");
            assertEquals(1, c.vitals.size());
            Vitals v = c.vitals.get(0);
            assertEquals(Arrays.asList(88, 18, 124, 81, 97, 4), Arrays.asList(v.pulse, v.respRate, v.systolic, v.diastolic, v.spo2, v.pain));
            assertEquals(Tccc.Avpu.VERBAL, v.avpu);
            assertEquals(System.currentTimeMillis(), v.time, 90000);
            assertEquals("Test notes, line 1\nline 2", c.notes); assertEquals("TEST-MEDIC", c.firstResponder);
        }
        assertShown(made, Live.casualty(made));
    }

    @Test public void everyQuickTreatmentIsRecorded() throws Exception {
        Live.newCard(UID, ROSTER, null);
        Live.openCard(UID, ROSTER);
        List<String> want = new ArrayList<>();
        String[] sites = { "R arm", "L arm", "R leg", "L leg", "Junctional", "Truncal" };
        for (int i = 0; i < sites.length; i++) {
            Live.tap(R.string.quick_tourniquet);
            Live.pick(InAtak.item(R.array.tq_site_labels, i));
            want.add("M " + (i < 4 ? Treatment.TQ_EXTREMITY : i == 4 ? Treatment.TQ_JUNCTIONAL : Treatment.TQ_TRUNCAL) + " " + sites[i]);
        }
        int[] quick = { R.string.quick_pressure_dressing, R.string.quick_chest_seal, R.string.quick_npa, R.string.quick_txa, R.string.quick_hypothermia };
        String[] given = { "M " + Treatment.DRESSING_PRESSURE, "R " + Treatment.CHEST_SEAL, "A " + Treatment.NPA, "C " + Treatment.TXA, "H " + Treatment.HYPOTHERMIA_PREVENTION };
        for (int i = 0; i < quick.length; i++) { Live.tap(quick[i]); want.add(given[i] + " "); }
        assertTreatments(want);
    }

    @Test public void everyTreatmentOfTheListsIsRecorded() throws Exception {
        Live.newCard(UID, ROSTER, null);
        Live.openCard(UID, ROSTER);
        List<String> want = new ArrayList<>();
        for (Object[] tx : FullCard.TREATMENTS) {
            Tccc.March g = (Tccc.March) tx[0];
            String code = (String) tx[1], detail = (String) tx[2];
            boolean other = !CODES.contains(code);
            Live.tap(R.string.add_other_treatment);
            String[] group = InAtak.item(R.array.march_labels, g.ordinal());
            Live.pick(g.name() + " - " + group[0], g.name() + " - " + group[1]);
            Live.pick(other ? InAtak.texts(R.string.other_ellipsis) : InAtak.item(R.array.tx_code_labels, CODES.indexOf(code)));
            if (other) Live.type(R.string.hint_treatment, code);
            Live.type(R.string.hint_treatment_detail, detail);
            Live.tap(R.string.add);
            want.add(g + " " + code + " " + detail);
        }
        assertTreatments(want);
    }

    private static void assertTreatments(List<String> want) throws Exception {
        Live.tap(R.string.save_only);
        InAtak.waitFor("the treatments in the database", 15, () -> CardBridge.project(Live.stored(UID)).treatments.size() == want.size());
        List<String> got = new ArrayList<>();
        for (Treatment t : Live.casualty(UID).treatments) got.add(t.group + " " + t.code + " " + t.detail);
        Collections.sort(want);
        Collections.sort(got);
        assertEquals(want, got);
        assertShown(UID, Live.casualty(UID));
    }

    @Test public void aFullCardIsShownWholeAndSavingItChangesNothing() throws Exception {
        full();
        String was = Live.card(UID).canonical();
        assertShown(UID, Live.casualty(UID));
        Live.tap(R.string.save_only);
        Live.waitText(InAtak.texts(R.string.add_at_map_centre));
        assertEquals(was, Live.card(UID).canonical());
        assertEquals(was, Live.stored(UID).canonical());
    }

    @Test public void everyFieldCanBeChangedOrEmptied() throws Exception {
        full();
        Live.openCard(UID, ROSTER);
        int[] text = { R.string.hint_name, R.string.hint_unit, R.string.hint_allergies, R.string.hint_blood, R.string.hint_moi_other,
                R.string.hint_notes, R.string.hint_first_responder };
        for (int hint : text) Live.type(hint, "");
        Live.pick(R.string.label_sex, R.array.sex_labels, 0);
        Live.pickPrecedence(Tccc.Precedence.CONVENIENCE);
        Live.pick(R.string.label_type, R.array.patient_type_labels, Tccc.PatientType.AMBULATORY.ordinal());
        Live.pick(R.string.label_nationality, R.array.nationality_choice_labels, 6);
        Live.pick(R.string.label_status, R.array.status_labels, Tccc.Status.RETURNED_TO_DUTY.ordinal());
        for (Tccc.Mechanism m : Tccc.Mechanism.values()) mechanism(m);
        Live.tap(R.string.unknown_short);
        Live.tap(R.string.mode_all_injuries);
        // Each wound, reading and treatment has an X that takes it out.
        for (int i = 0; InAtak.onUi(() -> Live.find(Button.class, Live.is("X")) != null); i++) {
            assertTrue("rows are taken out", i < 60);
            InAtak.onUi(() -> Live.find(Button.class, Live.is("X")).performClick());
        }
        Live.burnsOnly();
        Live.tap(R.string.tbsa_button);
        Live.tap(R.string.tbsa_use_sum);
        Live.tap(R.string.mode_all_injuries);
        Live.tap(R.string.save_only);
        InAtak.waitFor("the changes in the database", 15, () -> CardBridge.project(Live.stored(UID)).name.isEmpty());
        Casualty c = Live.casualty(UID);
        assertEquals("", c.name + c.unit + c.allergies + c.bloodType + c.mechanismOther + c.notes + c.firstResponder + c.sex);
        assertEquals(ROSTER, c.rosterId);
        assertEquals(Tccc.Precedence.CONVENIENCE, c.precedence); assertEquals(Tccc.PatientType.AMBULATORY, c.patientType);
        assertEquals(Tccc.Nationality.EPW, c.nationality); assertEquals(Tccc.Status.RETURNED_TO_DUTY, c.status);
        assertTrue(c.mechanisms.toString(), c.mechanisms.isEmpty());
        assertEquals(0, c.timeOfInjury);
        assertEquals(0, c.injuries.size() + c.vitals.size() + c.treatments.size());
        assertTrue(c.tbsaEstimate < 0);
        assertShown(UID, c);
    }

    // ------------------------------------------------------------------

    /** The full card as another device made it. */
    private static void full() throws Exception {
        Casualty c = FullCard.make(UID, System.currentTimeMillis() - 3600000);
        Card card = new Card(UID);
        CardBridge.applyEdit(card, new Card(UID), c, "TEST-DEVICE-A", "MEDIC-A", System.currentTimeMillis());
        Live.receive(card);
        InAtak.waitFor("the card in the database", 15, () -> Live.stored(UID) != null);
    }

    private static void mechanism(Tccc.Mechanism m) throws Exception {
        String[] name = InAtak.item(R.array.mechanism_labels, m.ordinal());
        Live.tap(CheckBox.class, Live.is(name), name[0]);
    }

    /** One set of vitals; AVPU is pressed {@code avpu} times. */
    static void vitals(String pulse, String rr, String sbp, String dbp, String spo2, String pain, int avpu) throws Exception {
        Live.tap(R.string.add_vitals);
        fill(pulse, rr, sbp, dbp, spo2, pain);
        for (int i = 0; i < avpu; i++) Live.choose("AVPU");
        Live.tap(R.string.add);
    }

    static void fill(String pulse, String rr, String sbp, String dbp, String spo2, String pain) throws Exception {
        Live.type(R.string.hint_pulse, pulse); Live.type(R.string.hint_resp_rate, rr);
        Live.type(R.string.hint_systolic, sbp); Live.type(R.string.hint_diastolic, dbp);
        Live.type(R.string.hint_spo2, spo2); Live.type(R.string.hint_pain, pain);
    }

    private static void injury(Casualty c, String where, String type, String view) {
        for (Injury i : c.injuries)
            if (i.location.equals(where)) { assertEquals(type, i.type); assertEquals(view, i.onDiagram() ? i.view : ""); return; }
        throw new AssertionError("no injury at " + where);
    }

    /** Opened again, the screen has each value of the card. */
    private static void assertShown(String uid, Casualty c) throws Exception {
        Live.openCard(uid, c.label());
        assertEquals(c.rosterId, Live.typed(R.string.hint_roster)); assertEquals(c.name, Live.typed(R.string.hint_name));
        assertEquals(c.unit, Live.typed(R.string.hint_unit)); assertEquals(c.allergies, Live.typed(R.string.hint_allergies));
        assertEquals(c.bloodType, Live.typed(R.string.hint_blood)); assertEquals(c.mechanismOther, Live.typed(R.string.hint_moi_other));
        assertEquals(c.notes, Live.typed(R.string.hint_notes)); assertEquals(c.firstResponder, Live.typed(R.string.hint_first_responder));
        if (!c.incident.isEmpty()) Live.waitText(InAtak.texts(R.string.incident_line, c.incident));
        Live.waitPicked(R.string.label_sex, InAtak.item(R.array.sex_labels, c.sex.isEmpty() ? 0 : c.sex.equals("M") ? 1 : 2));
        Live.waitPicked(R.string.label_type, InAtak.item(R.array.patient_type_labels, c.patientType.ordinal()));
        Live.waitPicked(R.string.label_nationality, InAtak.item(R.array.nationality_choice_labels,
                io.github.vipersq.casualtykit.core.Nationalities.indexOf(c)));
        Live.waitPicked(R.string.label_status, InAtak.item(R.array.status_labels, c.status.ordinal()));
        String[] p = InAtak.item(R.array.precedence_labels, c.precedence.ordinal());
        Live.waitPicked(R.string.label_precedence, new String[] { c.precedence.letter + "  " + p[0], c.precedence.letter + "  " + p[1] });
        for (Tccc.Mechanism m : Tccc.Mechanism.values()) {
            final String[] name = InAtak.item(R.array.mechanism_labels, m.ordinal());
            assertEquals(m.name(), c.mechanisms.contains(m), InAtak.onUi(() -> ((CheckBox) Live.find(CheckBox.class, Live.is(name))).isChecked()));
        }
        if (c.timeOfInjury <= 0) Live.waitText(InAtak.texts(R.string.time_of_injury_unknown));
        else assertFalse(Live.shows(Live.is(InAtak.texts(R.string.time_of_injury_unknown))));
        for (Vitals v : c.vitals) Live.waitFor(TextView.class, Live.has(v.summary()), v.summary());
        for (Treatment t : c.treatments) {
            int i = CODES.indexOf(t.code);
            String[] label = i < 0 ? Live.same(t.code) : InAtak.item(R.array.tx_code_labels, i);
            Live.waitFor(TextView.class, Live.has(t.group + "  " + label[0], t.group + "  " + label[1]), t.summary());
            if (i < 0 || !t.isTourniquet()) Live.waitFor(TextView.class, Live.has(t.detail), t.summary());
        }
        if (c.injuries.isEmpty()) return;
        Live.tap(R.string.mode_all_injuries);
        for (int i = 0; i < c.injuries.size(); i++) Live.waitFor(TextView.class, Live.has((i + 1) + ".  "), "injury " + (i + 1));
    }
}
