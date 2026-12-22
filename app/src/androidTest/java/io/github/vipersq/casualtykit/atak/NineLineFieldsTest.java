package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;

import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.NineLine;
import io.github.vipersq.casualtykit.core.Readout;
import io.github.vipersq.casualtykit.core.Tccc;

/** Every field of the 9-line form: entered, read back from ATAK's marker, and shown again to be edited. */
@RunWith(InPlugin.class)
public class NineLineFieldsTest {
    private static final String UID = Live.PREFIX + "NINE-F001", ROSTER = "TSTN0F1", TITLE = Live.TITLE + "ALL";
    private static final int[] TEXTS = { R.string.hint_frequency, R.string.hint_callsign, R.string.hint_other_equipment, R.string.hint_marking_detail,
            R.string.hint_nbc, R.string.hint_terrain_other, R.string.hint_remarks };
    private static final String[] VALUES = { "46.25", "TEST-PZ", "Stokes litter", "VS-17 orange", "C", "Wires to the north", "Test remarks, line 9" };
    private static final int[] BOXES = { R.string.hoist, R.string.extraction, R.string.ventilator, R.string.slope, R.string.rough, R.string.loose };

    @Before public void card() throws Exception {
        Live.begin();
        Live.newCard(UID, ROSTER, c -> c.patientType = Tccc.PatientType.LITTER);
    }

    @After public void clean() throws Exception { Live.end(); }

    private static void only() throws Exception {
        Live.waitFor(CheckBox.class, Live.has(ROSTER), "the card");
        InAtak.onUi(() -> {
            for (TextView v : Live.all(CheckBox.class))
                if (v.getText().toString().matches("(?s).+ [A-E] .+") && ((CheckBox) v).isChecked() != v.getText().toString().contains(ROSTER)) v.performClick();
            return null;
        });
    }

    private static boolean ticked(int box) throws Exception {
        String[] t = InAtak.texts(box);
        return InAtak.onUi(() -> ((CheckBox) Live.find(CheckBox.class, Live.is(t))).isChecked());
    }

    private static void tick(int box) throws Exception { String[] t = InAtak.texts(box); Live.tap(CheckBox.class, Live.is(t), t[0]); }

    private static void send() throws Exception {
        Live.tap(R.string.review_send);
        Live.waitText(InAtak.texts(R.string.send_title));
        Live.tap(R.string.send);
    }

    private static void edit(NineLine n) throws Exception {
        // An edited request is on screen after it is sent. Opened once more, it would come up over the form.
        if (!Live.shows(Live.is(InAtak.texts(R.string.edit_resend)))) Live.open(CasualtyMenu.OPEN_REQUEST, n.uid);
        Live.tap(R.string.edit_resend);
        Live.waitText(InAtak.texts(R.string.edit_request_title, TITLE));
    }

    @Test public void everyFieldIsSentShownAndCanBeEmptied() throws Exception {
        Live.open("");
        Live.tap(R.string.nine_line_request);
        only();
        Live.tap(Button.class, Live.has(InAtak.texts(R.string.pickup_site)), "pickup site");
        Live.pick(InAtak.texts(R.string.map_centre));
        Live.type(R.string.hint_request_title, TITLE);
        for (int i = 0; i < TEXTS.length; i++) Live.type(TEXTS[i], VALUES[i]);
        for (int b : BOXES) tick(b);
        Live.pick(R.string.label_security, R.array.security_labels, Tccc.Security.ENEMY_ESCORT.ordinal());
        Live.pick(R.string.label_marking, R.array.marking_labels, Tccc.Marking.OTHER.ordinal());
        send();
        InAtak.waitFor("the request on the map", 15, () -> Live.request(TITLE) != null);
        NineLine n = Live.request(TITLE);
        assertTexts(n, VALUES);
        assertTrue(n.hoist && n.extraction && n.ventilator && n.terrainSlope && n.terrainRough && n.terrainLoose);
        assertEquals(Tccc.Security.ENEMY_ESCORT, n.security);
        assertEquals(Tccc.Marking.OTHER, n.marking);
        assertEquals(1, n.litter);
        assertEquals(Collections.singletonList(UID), n.casualtyUids);
        String read = Readout.nineLine(n);
        for (String v : VALUES) assertTrue(v + " in " + read, read.contains(v));

        edit(n);
        assertEquals(TITLE, Live.typed(R.string.hint_request_title));
        for (int i = 0; i < TEXTS.length; i++) assertEquals(VALUES[i], Live.typed(TEXTS[i]));
        for (int b : BOXES) assertTrue(InAtak.texts(b)[0], ticked(b));
        Live.waitPicked(R.string.label_security, InAtak.item(R.array.security_labels, Tccc.Security.ENEMY_ESCORT.ordinal()));
        Live.waitPicked(R.string.label_marking, InAtak.item(R.array.marking_labels, Tccc.Marking.OTHER.ordinal()));
        Live.waitPicked(R.string.pickup_site, InAtak.texts(R.string.keep_site));

        for (int t : TEXTS) Live.type(t, "");
        for (int b : BOXES) tick(b);
        Live.pick(R.string.label_security, R.array.security_labels, Tccc.Security.NO_ENEMY.ordinal());
        Live.pick(R.string.label_marking, R.array.marking_labels, Tccc.Marking.NONE.ordinal());
        send();
        InAtak.waitFor("the emptied request on the map", 15, () -> Live.request(TITLE).rev > n.rev);
        NineLine now = Live.request(TITLE);
        assertTexts(now, new String[] { "", "", "", "", "", "", "" });
        assertTrue(!now.hoist && !now.extraction && !now.ventilator && !now.terrainSlope && !now.terrainRough && !now.terrainLoose);
        assertEquals(Tccc.Security.NO_ENEMY, now.security);
        assertEquals(Tccc.Marking.NONE, now.marking);
        assertEquals(n.uid, now.uid);
    }

    private static void assertTexts(NineLine n, String[] v) {
        assertEquals(String.join("|", v), String.join("|", n.freq, n.callsign, n.equipmentOther, n.markingOther, n.nbc, n.terrainOther, n.remarks));
    }

    /** Each choice of lines 6 and 7, one after the other in one request. */
    @Test public void everySecurityAndMarkingIsSent() throws Exception {
        NineLine first = NineLine.fromCasualties(TITLE, Collections.singletonList(Live.casualty(UID)), 0.5, 0.5);
        Live.receive(CotCodec.toCot(first, System.currentTimeMillis(), Repo.STALE_MS));
        InAtak.waitFor("the request on the map", 15, () -> Live.request(TITLE) != null);
        for (Tccc.Marking m : Tccc.Marking.values()) {
            Tccc.Security s = Tccc.Security.values()[m.ordinal() % Tccc.Security.values().length];
            int rev = Live.request(TITLE).rev;
            edit(first);
            Live.pick(R.string.label_security, R.array.security_labels, s.ordinal());
            Live.pick(R.string.label_marking, R.array.marking_labels, m.ordinal());
            send();
            InAtak.waitFor("the request with " + m, 15, () -> Live.request(TITLE).rev > rev);
            assertEquals(s, Live.request(TITLE).security);
            assertEquals(m, Live.request(TITLE).marking);
        }
    }
}
