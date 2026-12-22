package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.widget.CheckBox;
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
        CardFieldsTest.vitals("301", "100", "301", "251", "101", "11", 0);
        Live.said(R.string.no_valid_values);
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

    @Test public void aValueOutOfRangeIsNeverRecordedWithTheOthers() throws Exception {
        Live.openCard(UID, ROSTER);
        CardFieldsTest.vitals("301", "18", "120", "251", "101", "11", 0);
        CardFieldsTest.vitals("88", "100", "301", "80", "97", "3", 0);
        Live.tap(R.string.save_only);
        InAtak.waitFor("both readings", 15, () -> Live.casualty(UID).vitals.size() == 2);
        Vitals a = Live.casualty(UID).vitals.get(0), b = Live.casualty(UID).vitals.get(1);
        assertEquals(java.util.Arrays.asList(null, 18, 120, null, null, null), java.util.Arrays.asList(a.pulse, a.respRate, a.systolic, a.diastolic, a.spo2, a.pain));
        assertEquals(java.util.Arrays.asList(88, null, null, 80, 97, 3), java.util.Arrays.asList(b.pulse, b.respRate, b.systolic, b.diastolic, b.spo2, b.pain));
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
