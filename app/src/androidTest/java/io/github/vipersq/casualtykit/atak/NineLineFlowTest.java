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

import java.util.Arrays;
import java.util.Collections;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.NineLine;
import io.github.vipersq.casualtykit.core.Readout;
import io.github.vipersq.casualtykit.core.Tccc;

/** 9-line requests: made from cards, read back from ATAK's marker, shown, changed, and changed by two at once. */
@RunWith(InPlugin.class)
public class NineLineFlowTest {
    private static final String A = Live.PREFIX + "NINE-000A", B = Live.PREFIX + "NINE-000B", TITLE = Live.TITLE + "1";

    @Before public void cards() throws Exception {
        Live.begin();
        Live.newCard(A, "TSTN00A", c -> { c.precedence = Tccc.Precedence.URGENT; c.patientType = Tccc.PatientType.LITTER; c.nationality = Tccc.Nationality.US_CIVILIAN; });
        Live.newCard(B, "TSTN00B", c -> { c.precedence = Tccc.Precedence.ROUTINE; c.patientType = Tccc.PatientType.AMBULATORY; c.nationality = Tccc.Nationality.NONUS_MILITARY; });
    }

    @After public void clean() throws Exception { Live.end(); }

    /** Ticks only these cards. The form starts with every card on scene, and sending changes their status. */
    private static void only(final String... rosters) throws Exception {
        Live.waitFor(CheckBox.class, Live.has(rosters), "the cards to evacuate");
        InAtak.onUi(() -> {
            int ticked = 0;
            for (TextView v : Live.all(CheckBox.class)) {
                // A row of a card has its precedence letter; the other boxes are of lines 4 and 9.
                if (!v.getText().toString().matches("(?s).+ [A-E] .+")) continue;
                if (((CheckBox) v).isChecked() != Live.has(rosters).ok(v)) v.performClick();
                if (((CheckBox) v).isChecked()) ticked++;
            }
            assertEquals(rosters.length, ticked);
            return null;
        });
    }

    private static void send() throws Exception {
        Live.tap(R.string.review_send);
        Live.waitText(InAtak.texts(R.string.send_title));
        assertTrue(Live.message(), Live.message().startsWith("9-LINE " + TITLE + "\n"));
        Live.tap(R.string.send);
    }

    private static NineLine make() throws Exception {
        Live.open("");
        Live.tap(R.string.nine_line_request);
        only("TSTN00A", "TSTN00B");
        Live.tap(Button.class, Live.has(InAtak.texts(R.string.pickup_site)), "pickup site");
        Live.pick(InAtak.texts(R.string.map_centre));
        Live.type(R.string.hint_request_title, TITLE);
        Live.type(R.string.hint_frequency, "38.90");
        Live.type(R.string.hint_callsign, "TEST-LZ");
        Live.tap(CheckBox.class, Live.is(InAtak.texts(R.string.hoist)), "hoist");
        Live.pick(R.string.label_security, R.array.security_labels, Tccc.Security.POSSIBLE_ENEMY.ordinal());
        Live.pick(R.string.label_marking, R.array.marking_labels, Tccc.Marking.SMOKE.ordinal());
        Live.type(R.string.hint_marking_detail, "GREEN");
        Live.tap(CheckBox.class, Live.is(InAtak.texts(R.string.rough)), "rough");
        Live.type(R.string.hint_remarks, "TEST REMARKS");
        send();
        InAtak.waitFor("the request on the map", 15, () -> Live.request(TITLE) != null);
        return Live.request(TITLE);
    }

    private static void editForm(NineLine n) throws Exception {
        Live.open(CasualtyMenu.OPEN_REQUEST, n.uid);
        Live.tap(R.string.edit_resend);
        Live.waitText(InAtak.texts(R.string.edit_request_title, TITLE));
    }

    private static NineLine byAnother(NineLine n, String remarks) throws Exception {
        n.rev++;
        n.remarks = remarks;
        n.updated = System.currentTimeMillis();
        Live.receive(CotCodec.toCot(n, System.currentTimeMillis(), Repo.STALE_MS));
        InAtak.waitFor("the change of the other device", 15, () -> Live.request(TITLE).remarks.equals(remarks));
        return n;
    }

    @Test public void aRequestIsMadeFromCardsAndReadBack() throws Exception {
        NineLine n = make();
        assertTrue(n.fromKit);
        assertEquals("38.90", n.freq);
        assertEquals("TEST-LZ", n.callsign);
        int[] three = new int[Tccc.Precedence.values().length], eight = new int[Tccc.Nationality.values().length];
        three[Tccc.Precedence.URGENT.ordinal()] = three[Tccc.Precedence.ROUTINE.ordinal()] = 1;
        eight[Tccc.Nationality.US_CIVILIAN.ordinal()] = eight[Tccc.Nationality.NONUS_MILITARY.ordinal()] = 1;
        assertEquals(Arrays.toString(three), Arrays.toString(n.precedence));
        assertTrue(n.hoist && !n.extraction && !n.ventilator);
        assertEquals(1, n.litter);
        assertEquals(1, n.ambulatory);
        assertEquals(Tccc.Security.POSSIBLE_ENEMY, n.security);
        assertEquals(Tccc.Marking.SMOKE, n.marking);
        assertEquals("GREEN", n.markingOther);
        assertEquals(Arrays.toString(eight), Arrays.toString(n.nationality));
        assertTrue(n.terrainRough && !n.terrainSlope && !n.terrainLoose);
        assertEquals("TEST REMARKS", n.remarks);
        assertEquals("the most urgent first", Arrays.asList(A, B), n.casualtyUids);
        assertEquals(2, n.zmist.size());
        InAtak.waitFor("both cards requested", 10, () -> Live.card(A).status() == Tccc.Status.EVAC_REQUESTED
                && Live.card(B).status() == Tccc.Status.EVAC_REQUESTED);

        // From the list of requests, line by line in both views.
        Live.tap(Button.class, Live.has(Live.part(R.string.requests_button)), "the requests");
        Live.tap(TextView.class, Live.is(TITLE), "the request");
        Live.tap(R.string.request_view_short);
        for (String line : Readout.nineLine(n).split("\n"))
            if (line.matches("[2-9]: .*")) Live.waitText(line.substring(3));
        Live.tap(R.string.request_view_detail);
        for (int i = 0; i < 9; i++) Live.waitText(InAtak.item(R.array.nine_line_names, i));
        String[] smoke = InAtak.item(R.array.marking_labels, Tccc.Marking.SMOKE.ordinal());
        Live.waitText("C " + smoke[0] + " GREEN", "C " + smoke[1] + " GREEN");
        assertTrue(Live.shows(Live.has("TSTN00A")) && Live.shows(Live.has("TSTN00B")));
    }

    @Test public void anEditedRequestIsTheSameOneAndLetsACardGo() throws Exception {
        NineLine was = make();
        InAtak.waitFor("both cards requested", 10, () -> Live.card(B).status() == Tccc.Status.EVAC_REQUESTED);
        editForm(was);
        assertEquals("TEST REMARKS", Live.typed(R.string.hint_remarks));
        only("TSTN00A");
        Live.type(R.string.hint_remarks, "CHANGED");
        send();
        InAtak.waitFor("the edit on the map", 15, () -> Live.request(TITLE).remarks.equals("CHANGED"));
        NineLine n = Live.request(TITLE);
        assertEquals(was.uid, n.uid);
        assertEquals(was.rev + 1, n.rev);
        assertEquals(Collections.singletonList(A), n.casualtyUids);
        assertEquals(1, n.litter);
        assertEquals(0, n.ambulatory);
        assertEquals("the place is kept", was.lat, n.lat, 1e-5);
        assertEquals(Tccc.Security.POSSIBLE_ENEMY, n.security);
        assertTrue(n.hoist);
        InAtak.waitFor("the card taken out is back on scene", 10, () -> Live.card(B).status() == Tccc.Status.ACTIVE);
        assertEquals(Tccc.Status.EVAC_REQUESTED, Live.card(A).status());
    }

    @Test public void aRequestChangedMeanwhileIsNotOverwrittenUnasked() throws Exception {
        NineLine was = make();
        editForm(was);
        Live.type(R.string.hint_remarks, "MINE");
        byAnother(was, "THEIRS");
        send();
        Live.waitText(InAtak.texts(R.string.conflict_title));
        assertEquals("nothing is sent yet", "THEIRS", Live.request(TITLE).remarks);
        Live.tap(R.string.reload);
        InAtak.waitFor("the form with the other's change", 10, () -> Live.typed(R.string.hint_remarks).equals("THEIRS"));

        Live.type(R.string.hint_remarks, "MINE AGAIN");
        int rev = byAnother(Live.request(TITLE), "THEIRS AGAIN").rev;
        send();
        Live.tap(R.string.send_anyway);
        InAtak.waitFor("mine on the map", 15, () -> Live.request(TITLE).remarks.equals("MINE AGAIN"));
        assertTrue("newer than the other's", Live.request(TITLE).rev > rev);
    }

    @Test public void aRequestOfAtaksOwnToolIsShown() throws Exception {
        Casualty c = Live.casualty(A);
        NineLine n = NineLine.fromCasualties(TITLE, Collections.singletonList(c), 0.5, 0.5);
        n.freq = "40.10"; n.callsign = "TEST-LZ"; n.security = Tccc.Security.ENEMY_CAUTION; n.remarks = "STOCK";
        String xml = CotCodec.toCot(n, System.currentTimeMillis(), Repo.STALE_MS), tag = CotCodec.DETAIL_NINE_LINE;
        String stock = xml.replaceAll("<" + tag + "\\b[^>]*?(/>|>.*?</" + tag + ">)", "");
        assertFalse(stock.contains(tag));
        Live.receive(stock);
        InAtak.waitFor("the request on the map", 15, () -> Live.request(TITLE) != null);
        assertFalse(Live.request(TITLE).fromKit);
        Live.open(CasualtyMenu.OPEN_REQUEST, n.uid);
        Live.waitText(InAtak.texts(R.string.section_request));
        Live.tap(R.string.request_view_short);
        Live.waitText("40.10 / TEST-LZ");
        Live.waitText("1A");
        Live.waitText("E " + Tccc.Security.ENEMY_CAUTION);
        assertEquals("a request received changes no card", Tccc.Status.ACTIVE, Live.card(A).status());
    }
}
