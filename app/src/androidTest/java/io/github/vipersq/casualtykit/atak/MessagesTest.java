package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

import com.atakmap.coremap.filesystem.FileSystemUtils;

import io.github.vipersq.casualtykit.core.NineLine;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Vitals;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;
import io.github.vipersq.casualtykit.core.crdt.Entry;

/** What the plugin says when something entered cannot be used, or cannot be done, and that nothing is changed then. */
@RunWith(InPlugin.class)
public class MessagesTest {
    private static final String UID = Live.PREFIX + "MSG-0001", ROSTER = "TSTE001";
    private String made;
    private File file;

    @Before public void card() throws Exception {
        Live.begin();
        Live.newCard(UID, ROSTER, null);
    }

    @After public void clean() throws Exception {
        Live.end();
        if (made != null) Live.forget(made);
        if (file != null) file.delete();
    }

    @Test public void vitalsWithoutAValidValueAreNotAdded() throws Exception {
        Live.openCard(UID, ROSTER);
        CardFieldsTest.vitals("", "", "", "", "", "", 0);
        Live.said(R.string.no_valid_values);
        // The dialog stays, with what was entered.
        CardFieldsTest.fill("301", "100", "301", "251", "101", "11");
        Live.tap(R.string.add);
        InAtak.waitFor("every field is marked", 10, () -> InAtak.onUi(() -> {
            int marked = 0;
            for (TextView e : Live.all(EditText.class)) if (e.getError() != null) marked++;
            return marked == 6;
        }));
        Live.tap(R.string.cancel);
        Live.waitText(InAtak.texts(R.string.no_vitals_dot));
        assertNull(Live.draft(UID));
        // The ends of what each field takes are taken.
        CardFieldsTest.vitals("300", "99", "300", "250", "100", "10", 0);
        CardFieldsTest.vitals("0", "0", "0", "0", "0", "0", 0);
        InAtak.waitFor("both readings", 10, () -> Live.draft(UID) != null && Live.draft(UID).casualty().vitals.size() == 2);
        List<Vitals> v = Live.draft(UID).casualty().vitals;
        assertEquals(300, (int) v.get(0).pulse); assertEquals(10, (int) v.get(0).pain);
        assertEquals(0, (int) v.get(1).systolic); assertEquals(0, (int) v.get(1).spo2);
    }

    /** Only this field is marked, with what it takes, and the cursor is in it. */
    private static void waitMarked(int field, int max) throws Exception {
        String[] name = InAtak.texts(field);
        List<String> want = java.util.Arrays.asList(InAtak.texts(R.string.vitals_range, name[0], max)[0], InAtak.texts(R.string.vitals_range, name[1], max)[1]);
        InAtak.waitFor("the mark at " + name[0], 10, () -> InAtak.onUi(() -> {
            int marked = 0;
            boolean here = false;
            for (TextView e : Live.all(EditText.class))
                if (e.getError() != null) { marked++; here |= want.contains(e.getError().toString()) && e.isFocused(); }
            return marked == 1 && here;
        }));
    }

    /** One value out of range holds the whole set back until it is corrected; the others stay as entered. */
    @Test public void aValueOutOfRangeIsPointedOutAndHoldsTheSetBack() throws Exception {
        Live.openCard(UID, ROSTER);
        Live.tap(R.string.add_vitals);
        String[] good = { "88", "18", "120", "80", "97", "3" };
        int[] field = { R.string.hint_pulse, R.string.hint_resp_rate, R.string.hint_systolic, R.string.hint_diastolic, R.string.hint_spo2, R.string.hint_pain };
        int[] max = { 300, 99, 300, 250, 100, 10 };
        for (int i = 0; i < field.length; i++) {
            CardFieldsTest.fill(good[0], good[1], good[2], good[3], good[4], good[5]);
            Live.type(field[i], String.valueOf(max[i] + 1));
            Live.tap(R.string.add);
            waitMarked(field[i], max[i]);
            assertEquals(String.valueOf(max[i] + 1), Live.typed(field[i]));
            assertEquals(good[(i + 1) % 6], Live.typed(field[(i + 1) % 6]));
        }
        assertNull("nothing is added", Live.draft(UID));
        Live.type(R.string.hint_pain, "3");
        Live.tap(R.string.add);
        Live.tap(R.string.save_only);
        InAtak.waitFor("the reading", 15, () -> Live.casualty(UID).vitals.size() == 1);
        Vitals v = Live.casualty(UID).vitals.get(0);
        assertEquals(java.util.Arrays.asList(88, 18, 120, 80, 97, 3), java.util.Arrays.asList(v.pulse, v.respRate, v.systolic, v.diastolic, v.spo2, v.pain));
    }

    @Test public void aDiastolicValueAloneIsAReading() throws Exception {
        Live.openCard(UID, ROSTER);
        CardFieldsTest.vitals("", "", "", "60", "", "", 0);
        Live.waitFor(TextView.class, Live.has("BP -/60"), "the reading");
        Live.tap(R.string.save_only);
        InAtak.waitFor("the reading", 15, () -> Live.casualty(UID).vitals.size() == 1);
        assertEquals(60, (int) Live.casualty(UID).vitals.get(0).diastolic);
    }

    /** A burned area that is no number, as another program might write it, does not keep the card out. */
    @Test public void aCardWithAnAreaThatIsNoNumberIsReceived() throws Exception {
        Card card = Live.edited(Live.card(UID), "TEST-DEVICE-B", "MEDIC-B", c -> c.notes = "With a bad area");
        card.observe(Entry.BURN, System.currentTimeMillis(), Card.attrs("loc", "Chest", "pct", "NaN", "depth", "FULL"));
        Live.receive(card);
        InAtak.waitFor("the card in the database", 15, () -> Live.stored(UID).canonical().equals(card.canonical()));
        Live.openCard(UID, ROSTER);
        assertEquals("With a bad area", Live.typed(R.string.hint_notes));
        Live.type(R.string.hint_unit, "UNIT-MINE");
        Live.tap(R.string.save_only);
        InAtak.waitFor("the edit in the database", 15, () -> "UNIT-MINE".equals(Live.stored(UID).field(CardBridge.UNIT)));
    }

    @Test public void theLastFourMustBeFourDigits() throws Exception {
        Live.openCard(UID, ROSTER);
        String[] before = Dd1380Export.folder().list();
        Live.tap(R.string.dd1380_export);
        InAtak.waitFor("the export dialog", 10, () -> {
            if (Live.shows(Live.is(InAtak.texts(R.string.dd1380_notice)))) Live.tap(R.string.ok);
            return Live.shows(Live.is(InAtak.texts(R.string.dd1380_do)));
        });
        Live.type(R.string.dd1380_last4_hint, "123");
        Live.tap(R.string.dd1380_do);
        Live.said(R.string.dd1380_last4_invalid);
        assertEquals("no file is made", before.length, Dd1380Export.folder().list().length);
    }

    @Test public void aRequestNeedsACasualty() throws Exception {
        Live.open("");
        Live.tap(R.string.nine_line_request);
        Live.waitFor(CheckBox.class, Live.has(ROSTER), "the card");
        InAtak.onUi(() -> {
            for (TextView v : Live.all(CheckBox.class)) if (((CheckBox) v).isChecked()) v.performClick();
            return null;
        });
        Live.type(R.string.hint_request_title, Live.TITLE + "NONE");
        Live.tap(R.string.review_send);
        Live.said(R.string.select_one);
        assertNull(Live.request(Live.TITLE + "NONE"));
    }

    @Test public void aNewCardIsNotOnTheMapBeforeItIsSaved() throws Exception {
        made = Live.newForm();
        Live.tap(R.string.show_on_map);
        Live.said(R.string.save_first);
    }

    @Test public void aCardThatLeftTheSceneWhileARequestListsItIsPointedOut() throws Exception {
        NineLine n = NineLine.fromCasualties(Live.TITLE + "LISTED", java.util.Collections.singletonList(Live.casualty(UID)), 0.5, 0.5);
        Live.receive(CotCodec.toCot(n, System.currentTimeMillis(), Repo.STALE_MS));
        InAtak.waitFor("the request on the map", 15, () -> Live.request(n.title) != null);
        Live.openCard(UID, ROSTER);
        Live.waitText(InAtak.texts(R.string.in_request, n.title));
        Live.pick(R.string.label_status, R.array.status_labels, Tccc.Status.EVACUATED.ordinal());
        Live.tap(R.string.save_only);
        Live.said(InAtak.texts(R.string.still_listed, ROSTER, n.title));
    }

    @Test public void aRequestThatIsGoneSaysSo() throws Exception {
        NineLine n = NineLine.fromCasualties(Live.TITLE + "GONE", java.util.Collections.singletonList(Live.casualty(UID)), 0.5, 0.5);
        Live.receive(CotCodec.toCot(n, System.currentTimeMillis(), Repo.STALE_MS));
        InAtak.waitFor("the request on the map", 15, () -> Live.request(n.title) != null);
        Live.open(CasualtyMenu.OPEN_REQUEST, n.uid);
        Live.waitText(InAtak.texts(R.string.open_in_atak));
        // Deleted in ATAK while its screen is open here.
        InAtak.onUi(() -> com.atakmap.android.maps.MapView.getMapView().getRootGroup().deepFindUID(n.uid).removeFromGroup());
        Live.tap(R.string.show_on_map);
        Live.said(R.string.request_gone);
        Live.tap(R.string.open_in_atak);
        Live.said(R.string.request_gone);
    }

    @Test public void savingWithoutSettlingAConflictSaysSo() throws Exception {
        Card base = Live.card(UID);
        Live.openCard(UID, ROSTER);
        Live.type(R.string.hint_unit, "UNIT-MINE");
        InAtak.waitFor("the draft", 10, () -> Live.draft(UID) != null);
        Live.receive(Live.edited(base, "TEST-DEVICE-B", "MEDIC-B", c -> c.unit = "UNIT-B"));
        Live.tap(R.string.save_only);
        Live.said(InAtak.texts(R.string.sync_saved_conflict, ROSTER));
        assertEquals("both are kept", 1, Live.card(UID).conflictingFields().size());
    }

    @Test public void aNameIsInAListOnce() throws Exception {
        List<String> was = HandoverList.teams();
        try {
            settings();
            Live.tap(R.string.handover_teams_edit); // the first of two is of the teams
            Live.type(R.string.hint_handover_teams, "TEST-TEAM");
            Live.tap(R.string.add);
            Live.type(R.string.hint_handover_teams, "test-team");
            Live.tap(R.string.add);
            Live.said(InAtak.texts(R.string.list_duplicate, "test-team"));
            Live.tap(R.string.ok);
            Live.said(R.string.handover_teams_saved);
            int n = 0;
            for (String t : HandoverList.teams()) if (t.equalsIgnoreCase("TEST-TEAM")) n++;
            assertEquals(1, n);
        } finally {
            HandoverList.setTeams(io.github.vipersq.casualtykit.core.crdt.HandoverTeams.join(was));
        }
    }

    @Test public void aFileThatIsNoSettingsFileIsRefused() throws Exception {
        for (String[] f : new String[][] { { "casualtykit-test-broken.pref", "this is not xml" },
                { "casualtykit-test-empty.pref", "<?xml version='1.0' standalone='yes'?><preferences><preference version=\"1\" name=\"other\"></preference></preferences>" } }) {
            File at = file = new File(FileSystemUtils.getItem("export"), f[0]);
            assertTrue("not a file of someone's", !at.exists());
            try (FileOutputStream o = new FileOutputStream(at)) { o.write(f[1].getBytes("UTF-8")); }
            settings();
            Live.tap(R.string.share_import);
            Live.waitText(InAtak.texts(R.string.share_import_pick));
            Live.tap(TextView.class, v -> v.getText().toString().startsWith(at.getName()) && v.getParent() instanceof ListView, at.getName());
            Live.said(InAtak.texts(f[1].startsWith("<") ? R.string.share_nothing : R.string.share_not_pref, at.getName()));
            assertTrue(at.delete());
        }
    }

    static void settings() throws Exception {
        Live.closePane();
        Live.open("");
        Live.waitText(InAtak.texts(R.string.add_at_map_centre));
        // Under the rows, which may be more than fit the screen.
        InAtak.waitFor("the settings", 20, () -> InAtak.onUi(() -> {
            TextView b = Live.find(android.widget.Button.class, Live.is(InAtak.texts(R.string.settings)));
            if (b != null) return b.performClick();
            Live.toTheEnd();
            return false;
        }));
        Live.waitText(InAtak.texts(R.string.dd1380_my_last4_edit));
    }
}
