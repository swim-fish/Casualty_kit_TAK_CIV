package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.widget.Button;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Treatment;
import io.github.vipersq.casualtykit.core.Vitals;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;
import io.github.vipersq.casualtykit.core.crdt.Entry;

/** Clinical judgements on the screens: precedence, status, AVPU, alerts of vital signs, times and handover. */
@RunWith(InPlugin.class)
public class ClinicalFlowTest {
    private static final String UID = Live.PREFIX + "CLIN-0001", ROSTER = "TSTC001";

    @Before public void card() throws Exception {
        Live.begin();
        Live.newCard(UID, ROSTER, null);
        Live.openCard(UID, ROSTER);
    }

    @After public void clean() throws Exception { Live.end(); }

    private static void save() throws Exception {
        Live.tap(R.string.save_only);
        Live.waitText(InAtak.texts(R.string.add_at_map_centre));
    }

    @Test public void everyPrecedenceIsKeptAndSetsTheMarker() throws Exception {
        for (Tccc.Precedence p : new Tccc.Precedence[] { Tccc.Precedence.URGENT, Tccc.Precedence.URGENT_SURGICAL, Tccc.Precedence.PRIORITY,
                Tccc.Precedence.CONVENIENCE, Tccc.Precedence.ROUTINE }) {
            Live.pickPrecedence(p);
            save();
            assertEquals(p, Live.card(UID).precedence());
            InAtak.waitFor(p + " in the database", 10, () -> Live.stored(UID).precedence() == p);
            Live.openCard(UID, ROSTER);
            String[] n = InAtak.item(R.array.precedence_labels, p.ordinal());
            Live.waitPicked(R.string.label_precedence, new String[] { p.letter + "  " + n[0], p.letter + "  " + n[1] });
        }
    }

    @Test public void everyStatusIsKept() throws Exception {
        for (Tccc.Status s : new Tccc.Status[] { Tccc.Status.EVAC_REQUESTED, Tccc.Status.EVACUATED, Tccc.Status.RETURNED_TO_DUTY,
                Tccc.Status.DECEASED, Tccc.Status.KIA, Tccc.Status.ACTIVE }) {
            Live.pick(R.string.label_status, R.array.status_labels, s.ordinal());
            save();
            assertEquals(s, Live.card(UID).status());
            InAtak.waitFor(s + " in the database", 10, () -> Live.stored(UID).status() == s);
            Live.openCard(UID, ROSTER);
            Live.waitPicked(R.string.label_status, InAtak.item(R.array.status_labels, s.ordinal()));
        }
    }

    @Test public void vitalsOutsideTheLimitsAreCalledOut() throws Exception {
        Live.quiet();
        CardFieldsTest.vitals("130", "8", "85", "50", "84", "9", 4);
        String alert = "HR high 130, SBP low 85, RR low 8, SpO2 low 84, AVPU U";
        Live.said(InAtak.texts(R.string.alert_toast, alert));
        Live.waitText(InAtak.texts(R.string.alert_line, alert));
        // Normal ones raise none, and the earlier alert stays with its reading.
        CardFieldsTest.vitals("80", "16", "120", "80", "98", "0", 1);
        Live.waitFor(TextView.class, Live.has("HR 80"), "the second reading");
        assertEquals(1, alertLines());
        save();
        List<Vitals> v = Live.casualty(UID).vitals;
        assertEquals(2, v.size());
        assertEquals(Tccc.Avpu.UNRESPONSIVE, v.get(0).avpu);
        assertEquals(Tccc.Avpu.ALERT, v.get(1).avpu);
    }

    private static int alertLines() throws Exception {
        return InAtak.onUi(() -> { int n = 0; for (TextView t : Live.all(TextView.class)) if (Live.has(Live.part(R.string.alert_line)).ok(t)) n++; return n; });
    }

    /** The limits themselves are in ClinicalRulesTest; this is that the form and the card use them. */
    @Test public void aReadingAtTheLimitsIsFineAndOneBeyondIsNot() throws Exception {
        CardFieldsTest.vitals("50", "10", "90", "60", "90", "10", 2);
        Live.waitFor(TextView.class, Live.has("HR 50 BP 90/60 RR 10 SpO2 90%"), "the lowest without an alert");
        CardFieldsTest.vitals("120", "30", "300", "250", "100", "0", 1);
        Live.waitFor(TextView.class, Live.has("HR 120 BP 300/250 RR 30 SpO2 100%"), "the highest without an alert");
        assertEquals(0, alertLines());
        CardFieldsTest.vitals("49", "9", "89", "60", "89", "0", 3);
        Live.waitText(InAtak.texts(R.string.alert_line, "HR low 49, SBP low 89, RR low 9, SpO2 low 89, AVPU P"));
        CardFieldsTest.vitals("121", "31", "90", "60", "90", "0", 0);
        Live.waitText(InAtak.texts(R.string.alert_line, "HR high 121, RR high 31"));
        assertEquals(2, alertLines());
        save();
        assertEquals(4, Live.casualty(UID).vitals.size());
    }

    @Test public void vitalsFromAnotherDeviceAreCalledOut() throws Exception {
        Live.receive(Live.edited(Live.card(UID), "TEST-DEVICE-B", "MEDIC-B",
                c -> c.vitals.add(new Vitals(System.currentTimeMillis()).pulse(40).spo2(80))));
        Live.said("CASUALTY " + ROSTER + ": [HR low 40, SpO2 low 80]");
    }

    @Test public void theAvpuButtonGoesThroughEveryLevel() throws Exception {
        Live.tap(R.string.add_vitals);
        for (Tccc.Avpu a : Tccc.Avpu.values()) {
            Live.choose("AVPU");
            Live.waitText(Live.both(R.string.avpu_value, InAtak.item(R.array.avpu_labels, a.ordinal())));
        }
        Live.choose("AVPU");
        Live.waitText(InAtak.texts(R.string.avpu_not_assessed));
        Live.choose("AVPU");
        Live.tap(R.string.add); // AVPU alone is a reading
        save();
        Vitals v = Live.casualty(UID).vitals.get(0);
        assertEquals(Tccc.Avpu.ALERT, v.avpu);
        assertEquals(Arrays.asList(null, null, null, null, null, null), Arrays.asList(v.pulse, v.respRate, v.systolic, v.diastolic, v.spo2, v.pain));
    }

    @Test public void timesCanBeSetEarlierAndNotAhead() throws Exception {
        long day = 86400000L, now = System.currentTimeMillis();
        // Injured yesterday at this time.
        Live.tap(R.string.time_button);
        Live.tap(R.string.now);
        Live.step(0, false);
        assertTrue(Live.canConfirm());
        Live.tap(R.string.ok);

        // Vitals taken yesterday, with a time ahead refused first.
        Live.tap(R.string.add_vitals);
        Live.type(R.string.hint_pulse, "77");
        Live.tap(R.string.time_button);
        ahead();
        assertFalse("a time ahead cannot be chosen", Live.canConfirm());
        Live.waitText(InAtak.texts(R.string.time_future));
        Live.step(0, false);
        assertTrue(Live.canConfirm());
        Live.tap(R.string.ok);
        Live.tap(R.string.add);
        save();
        Casualty c = Live.casualty(UID);
        assertEquals(now - day, c.timeOfInjury, 180000);
        assertEquals(77, (int) c.vitals.get(0).pulse);
        long at = c.vitals.get(0).time;
        assertTrue("yesterday: " + at, at > now - day && at < now - day + 2 * 3600000L + 180000);
    }

    /** One hour on, or one minute late in the day. */
    private static void ahead() throws Exception {
        boolean zulu = TimeDisplay.zulu();
        Calendar c = Calendar.getInstance(zulu ? TimeZone.getTimeZone("UTC") : TimeZone.getDefault());
        if (c.get(Calendar.HOUR_OF_DAY) < 23) Live.step(1, true); else Live.step(2, true);
    }

    @Test public void theTimeOfARecordCanBeCorrected() throws Exception {
        Live.tap(R.string.quick_npa);
        save();
        long was = Live.casualty(UID).treatments.get(0).time;
        Live.openCard(UID, ROSTER);
        InAtak.onUi(() -> {
            TextView t = Live.find(TextView.class, v -> v.isClickable() && v.getContentDescription() != null && v.getContentDescription().toString().matches(".*\\d.*")
                    && !(v instanceof Button));
            return t.performClick();
        });
        Live.step(0, false);
        Live.tap(R.string.ok);
        save();
        List<Treatment> tx = Live.casualty(UID).treatments;
        assertEquals("one record, not two", 1, tx.size());
        assertEquals(was - 86400000L, tx.get(0).time, 1000);
        Entry e = Live.card(UID).live(Entry.TX).get(0);
        assertTrue("the correction is known as one", Live.card(UID).correctedFrom(e) != null);
    }

    @Test public void aHandoverNeedsATeamAndIsKept() throws Exception {
        Live.tap(R.string.handover_button);
        Live.type(R.string.hint_handover_at, "LZ TEST");
        Live.tap(R.string.add);
        Live.said(R.string.handover_need_team);
        assertTrue(Live.card(UID).handovers().isEmpty());
        Live.tap(R.string.handover_button);
        Live.type(R.string.hint_handover_to, "TEST-MEDEVAC");
        Live.type(R.string.hint_handover_at, "LZ TEST");
        Live.tap(R.string.add);
        Live.said(InAtak.texts(R.string.handover_sent, ROSTER, "TEST-MEDEVAC"));
        Live.waitFor(TextView.class, Live.has(InAtak.texts(R.string.handover_to_at, "TEST-MEDEVAC", "LZ TEST")), "the handover");
        Entry e = Live.card(UID).handovers().get(0);
        assertEquals("TEST-MEDEVAC", e.get("to"));
        assertEquals("LZ TEST", e.get("at"));
        InAtak.waitFor("the handover in the database", 10, () -> !Live.stored(UID).handovers().isEmpty());

        // The next one takes its place, and says so first.
        Live.tap(R.string.handover_button);
        Live.waitFor(TextView.class, Live.has("TEST-MEDEVAC @ LZ TEST"), "the handover it replaces");
        Live.type(R.string.hint_handover_to, "TEST-ROLE2");
        Live.tap(R.string.add);
        InAtak.waitFor("the second handover", 10, () -> Live.card(UID).handovers().size() == 1 && Live.card(UID).handovers().get(0).get("to").equals("TEST-ROLE2"));
        assertEquals(2, Live.card(UID).live(Entry.HANDOVER).size());
        assertEquals("a handover does not change the card", "", CardBridge.project(Live.card(UID)).notes);
    }
}
