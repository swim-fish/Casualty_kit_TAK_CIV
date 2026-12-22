package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.widget.TextView;

import com.atak.plugins.impl.AtakPluginRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;
import io.github.vipersq.casualtykit.core.store.Draft;

/** Edits not saved yet: kept without a tap on save, taken up again, saved, given up. */
@RunWith(InPlugin.class)
public class DraftFlowTest {
    private static final String UID = Live.PREFIX + "DRAFT-0001", ROSTER = "TSTD001";
    private String before;

    @Before public void card() throws Exception {
        Live.begin();
        Live.newCard(UID, ROSTER, c -> c.precedence = Tccc.Precedence.URGENT);
        before = Live.card(UID).canonical();
    }

    @After public void clean() throws Exception { Live.end(); }

    @Test public void aTextIsKeptWithoutAnyTapAndSavedLater() throws Exception {
        Live.openCard(UID, ROSTER);
        assertNull("opening a card makes no draft", Live.draft(UID));
        Live.type(R.string.hint_unit, "NEW-UNIT");
        InAtak.waitFor("the draft in the database", 10, () -> {
            for (Draft d : Live.storedDrafts()) if (d.uid.equals(UID)) return d.casualty().unit.equals("NEW-UNIT");
            return false;
        });
        assertFalse(Live.draft(UID).isNew);
        assertEquals("the card itself is as it was", before, Live.card(UID).canonical());

        Live.tap(R.string.keep_draft_back);
        Live.waitText(InAtak.texts(R.string.add_at_map_centre));
        Live.openCard(UID, ROSTER);
        Live.waitPart(R.string.draft_from);
        assertEquals("NEW-UNIT", Live.typed(R.string.hint_unit));

        Live.tap(R.string.save_only);
        InAtak.waitFor("saved", 10, () -> Live.casualty(UID).unit.equals("NEW-UNIT"));
        assertNull("a saved card has no draft", Live.draft(UID));
        InAtak.waitFor("the draft gone from the database", 10, () -> {
            for (Draft d : Live.storedDrafts()) if (d.uid.equals(UID)) return false;
            return true;
        });
        assertEquals("TESTNAME", Live.casualty(UID).name);
    }

    @Test public void anOptionIsKeptAndGivenUp() throws Exception {
        Live.openCard(UID, ROSTER);
        Live.pickPrecedence(Tccc.Precedence.ROUTINE);
        InAtak.waitFor("the draft with the option", 10, () -> {
            Draft d = Live.draft(UID);
            return d != null && d.casualty().precedence == Tccc.Precedence.ROUTINE;
        });

        Live.tap(R.string.discard_edits);
        Live.tap(R.string.discard);
        InAtak.waitFor("the draft gone", 10, () -> Live.draft(UID) == null);
        assertEquals(before, Live.card(UID).canonical());
        Live.openCard(UID, ROSTER);
        assertFalse(Live.shows(Live.has(Live.part(R.string.draft_from))));
    }

    @Test public void editsLastThroughAStopOfThePlugin() throws Exception {
        Live.openCard(UID, ROSTER);
        // Stopped at once: not yet half a second after the last key.
        Live.type(R.string.hint_unit, "LAST-KEY");
        assertTrue(InAtak.onUi(() -> AtakPluginRegistry.get().unloadPlugin(InAtak.PLUGIN)));
        assertTrue(InAtak.onUi(() -> AtakPluginRegistry.get().loadPlugin(InAtak.PLUGIN)));
        InAtak.waitFor("the draft after the start", 30, () -> {
            Draft d = Live.draft(UID);
            return d != null && d.casualty().unit.equals("LAST-KEY");
        });
        Live.openCard(UID, ROSTER);
        Live.waitPart(R.string.draft_from);
        assertEquals("LAST-KEY", Live.typed(R.string.hint_unit));
        assertEquals(before, Live.card(UID).canonical());
    }

    @Test public void aNewCardIsADraftUntilSaved() throws Exception {
        int had = Live.drafts().size();
        Live.open("");
        Live.tap(R.string.add_at_map_centre);
        Live.type(R.string.hint_name, "TEST NEW CARD");
        InAtak.waitFor("a draft of the new card", 10, () -> Live.drafts().size() == had + 1);
        String uid = null;
        for (Draft d : Live.drafts()) if (d.casualty().name.equals("TEST NEW CARD")) { assertTrue(d.isNew); uid = d.uid; }
        assertNotNull(uid);
        try {
            assertNull("no card yet", Live.card(uid));
            Live.tap(R.string.save_only);
            final String saved = uid;
            InAtak.waitFor("the card", 10, () -> Live.card(saved) != null);
            assertEquals("TEST NEW CARD", Live.casualty(uid).name);
            assertTrue("says its nationality, which is a default here", Live.card(uid).has(CardBridge.NATIONALITY));
            assertNull(Live.draft(uid));
        } finally {
            Live.forget(uid);
        }
    }

    @Test public void theDraftOfAWithdrawnCardCanStillBeRead() throws Exception {
        Live.openCard(UID, ROSTER);
        Live.type(R.string.hint_unit, "NEW-UNIT");
        InAtak.waitFor("the draft", 10, () -> Live.draft(UID) != null);
        Live.tap(R.string.keep_draft_back);

        Card gone = Live.card(UID);
        gone.voidCard("TEST-DEVICE-B", System.currentTimeMillis(), "withdrawn");
        gone.callsign("TEST-DEVICE-B", "MEDIC-B");
        Live.receive(gone);
        assertTrue(Live.card(UID).isVoided());
        Casualty kept = Live.draft(UID).casualty();
        assertEquals("NEW-UNIT", kept.unit);
        // It is a row of the list, which is where it is opened from: no marker is left.
        Live.tap(TextView.class, Live.has(InAtak.texts(R.string.drafts_show_only)), "only the drafts");
        Live.tapRow(ROSTER);
        Live.waitPart(R.string.draft_withdrawn_note);
        assertEquals("NEW-UNIT", Live.typed(R.string.hint_unit));
        assertFalse("cannot be saved", Live.shows(Live.is(InAtak.texts(R.string.save_only))));
    }
}
