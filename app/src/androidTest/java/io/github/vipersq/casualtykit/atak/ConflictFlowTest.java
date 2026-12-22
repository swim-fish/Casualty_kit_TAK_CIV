package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Vitals;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;

/** A card edited here and on other devices at the same time: what merges, what is asked, and what is kept. */
@RunWith(InPlugin.class)
public class ConflictFlowTest {
    private static final String UID = Live.PREFIX + "MERGE-0001", ROSTER = "TSTM001";
    private Card base;

    @Before public void card() throws Exception {
        Live.begin();
        Live.newCard(UID, ROSTER, c -> { c.precedence = Tccc.Precedence.URGENT; c.notes = "Start."; });
        base = Live.card(UID);
    }

    @After public void clean() throws Exception { Live.end(); }

    private Card byB(Live.Change change) { return Live.edited(base, "TEST-DEVICE-B", "MEDIC-B", change); }

    /** Edits here, not saved, then B's edit of the same card arrives and the user reloads. */
    private void editThenReceive(int hint, String mine, Card theirs) throws Exception {
        Live.openCard(UID, ROSTER);
        Live.type(hint, mine);
        Live.receive(theirs);
        Live.tap(R.string.card_reload);
    }

    private void save() throws Exception {
        Live.tap(R.string.save_only);
        InAtak.waitFor("saved", 10, () -> Live.draft(UID) == null);
    }

    /** What is saved is in the database too, and B ends with the same card once it has ours. */
    private Card settled(Card theirs) throws Exception {
        final Card now = Live.card(UID);
        InAtak.waitFor("the card in the database", 10, () -> now.canonical().equals(Live.stored(UID).canonical()));
        assertEquals(now.canonical(), Card.merge(theirs, now).canonical());
        return now;
    }

    @Test public void editsOfDifferentFieldsMergeWithoutAQuestion() throws Exception {
        Card theirs = byB(c -> {
            c.name = "NAME-B";
            Vitals v = new Vitals(System.currentTimeMillis());
            v.pulse = 91;
            v.source = "manual";
            c.vitals.add(v);
        });
        editThenReceive(R.string.hint_unit, "UNIT-MINE", theirs);
        Live.waitPart(R.string.clash_updated);
        assertFalse(Live.shows(Live.is(InAtak.texts(R.string.clash_title))));
        assertEquals("NAME-B", Live.typed(R.string.hint_name));
        assertEquals("UNIT-MINE", Live.typed(R.string.hint_unit));
        save();
        Card now = settled(theirs);
        assertEquals("NAME-B", now.field(CardBridge.NAME));
        assertEquals("UNIT-MINE", now.field(CardBridge.UNIT));
        assertEquals(Integer.valueOf(91), Live.casualty(UID).latestVitals().pulse);
        assertTrue(now.conflictingFields().isEmpty());
    }

    @Test public void theValueOfTheOtherPersonIsTaken() throws Exception {
        Card theirs = byB(c -> c.unit = "UNIT-B");
        editThenReceive(R.string.hint_unit, "UNIT-MINE", theirs);
        Live.waitText(InAtak.texts(R.string.clash_title));
        Live.waitText(InAtak.texts(R.string.clash_open));
        assertTrue(Live.shows(Live.is(InAtak.texts(R.string.clash_mine, "UNIT-MINE"))));
        assertTrue("says who wrote it", Live.shows(v -> v.getText().toString().startsWith("MEDIC-B") && v.getText().toString().endsWith("UNIT-B")));
        Live.choose("UNIT-B");
        Live.waitText(InAtak.texts(R.string.clash_chosen));
        assertEquals("UNIT-B", Live.typed(R.string.hint_unit));
        save();
        assertEquals(Collections.singletonList("UNIT-B"), settled(theirs).fieldValues(CardBridge.UNIT));
    }

    @Test public void myOwnValueIsKeptByChoice() throws Exception {
        Card theirs = byB(c -> c.unit = "UNIT-B");
        editThenReceive(R.string.hint_unit, "UNIT-MINE", theirs);
        Live.choose("UNIT-MINE");
        Live.waitText(InAtak.texts(R.string.clash_chosen));
        save();
        assertEquals(Collections.singletonList("UNIT-MINE"), settled(theirs).fieldValues(CardBridge.UNIT));
    }

    @Test public void withoutAChoiceBothStayAndAreSettledLater() throws Exception {
        Card theirs = byB(c -> c.unit = "UNIT-B");
        editThenReceive(R.string.hint_unit, "UNIT-MINE", theirs);
        Live.waitText(InAtak.texts(R.string.clash_open));
        save();
        Card now = settled(theirs);
        assertEquals(new HashSet<>(Arrays.asList("UNIT-MINE", "UNIT-B")), new HashSet<>(now.fieldValues(CardBridge.UNIT)));
        assertEquals(Collections.singletonList(CardBridge.UNIT), now.conflictingFields());

        Live.openCard(UID, ROSTER);
        Live.waitText(InAtak.texts(R.string.sync_conflict_title));
        Live.choose("UNIT-B");
        InAtak.waitFor("the value on the form", 10, () -> Live.typed(R.string.hint_unit).equals("UNIT-B"));
        save();
        now = settled(theirs);
        assertTrue(now.conflictingFields().isEmpty());
        assertEquals("UNIT-B", now.field(CardBridge.UNIT));
        Live.openCard(UID, ROSTER);
        assertFalse(Live.shows(Live.is(InAtak.texts(R.string.sync_conflict_title))));
    }

    @Test public void savingWithoutAReloadLosesNothing() throws Exception {
        Card theirs = byB(c -> { c.unit = "UNIT-B"; c.name = "NAME-B"; });
        Live.openCard(UID, ROSTER);
        Live.type(R.string.hint_unit, "UNIT-MINE");
        Live.receive(theirs);
        Live.waitText(InAtak.texts(R.string.card_updated));
        save();
        Card now = settled(theirs);
        assertEquals("not edited here, so not put back", "NAME-B", now.field(CardBridge.NAME));
        assertEquals(new HashSet<>(Arrays.asList("UNIT-MINE", "UNIT-B")), new HashSet<>(now.fieldValues(CardBridge.UNIT)));
    }

    @Test public void bothNotesCanBeKept() throws Exception {
        Card theirs = byB(c -> c.notes = "Start. From B.");
        editThenReceive(R.string.hint_notes, "Start. From me.", theirs);
        Live.tap(R.string.clash_both);
        Live.waitText(InAtak.texts(R.string.clash_chosen));
        save();
        Card now = settled(theirs);
        assertEquals("Start. From me.\nFrom B.", now.field(CardBridge.NOTES));
        assertTrue(now.conflictingFields().isEmpty());
    }

    @Test public void aDraftIsMovedOntoTheCardAsItIsNow() throws Exception {
        Card theirs = byB(c -> { c.precedence = Tccc.Precedence.PRIORITY; c.name = "NAME-B"; });
        Live.openCard(UID, ROSTER);
        Live.pickPrecedence(Tccc.Precedence.ROUTINE);
        Live.tap(R.string.keep_draft_back);
        Live.receive(theirs);
        assertEquals(Tccc.Precedence.ROUTINE, Live.draft(UID).casualty().precedence);

        Live.openCard(UID, ROSTER);
        Live.waitText(InAtak.texts(R.string.clash_title));
        assertEquals("NAME-B", Live.typed(R.string.hint_name));
        String[] priority = InAtak.item(R.array.precedence_labels, Tccc.Precedence.PRIORITY.ordinal());
        Live.tap(android.widget.Button.class, v -> v.getText().toString().startsWith("MEDIC-B") && Live.has(priority).ok(v), "B's precedence");
        Live.waitText(InAtak.texts(R.string.clash_chosen));
        save();
        Card now = settled(theirs);
        assertEquals(Tccc.Precedence.PRIORITY, now.precedence());
        assertFalse(now.conflict(Card.WHAT_PRECEDENCE));
    }

    @Test public void twoOthersAtOnceAreAskedAboutHere() throws Exception {
        Card b = byB(c -> c.unit = "UNIT-B"), other = Live.edited(base, "TEST-DEVICE-C", "MEDIC-C", c -> c.unit = "UNIT-C");
        Live.receive(other);
        Live.receive(b);
        assertEquals("the order they come in does not matter", Card.merge(b, other).canonical(), Live.card(UID).canonical());
        Live.openCard(UID, ROSTER);
        Live.waitText(InAtak.texts(R.string.sync_conflict_title));
        assertNull("a question is no edit", Live.draft(UID));
        Live.choose("UNIT-C");
        InAtak.waitFor("the value on the form", 10, () -> Live.typed(R.string.hint_unit).equals("UNIT-C"));
        save();
        assertEquals(Collections.singletonList("UNIT-C"), settled(b).fieldValues(CardBridge.UNIT));
    }
}
