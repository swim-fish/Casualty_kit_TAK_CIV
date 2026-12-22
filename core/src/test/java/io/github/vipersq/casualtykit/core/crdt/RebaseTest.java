package io.github.vipersq.casualtykit.core.crdt;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Vitals;

/** Unsaved edits on a card that changes meanwhile: nobody's change may go without the user knowing. */
class RebaseTest {
    static final String A = "devA", B = "devB", C = "devC";
    static final long T = CardBridgeTest.T;
    static final Map<String, String> NONE = Collections.emptyMap();

    static Card base() {
        Card c = new Card("CASKIT-REBASE");
        CardBridge.applyEdit(c, new Card(c.uid), CardBridgeTest.legacy(), A, "MEDIC-A", T);
        return c;
    }
    static Card theirs(Card base, long ahead, CardBridgeTest.Change change) { return CardBridgeTest.edit(base, base, B, T + 1000 + ahead, change); }
    static Casualty form(Card seen, CardBridgeTest.Change change) { Casualty c = CardBridge.project(seen); change.to(c); return c; }
    static Card save(Rebase r, Card stored) {
        Card out = stored.copy();
        CardBridge.applyEdit(out, r.seen(r.form), r.form, A, "MEDIC-A", T + 5000, r.picks(r.form, r.keptPicks()));
        return out;
    }
    static TreeSet<String> set(String... v) { return new TreeSet<>(Arrays.asList(v)); }

    @ParameterizedTest @ValueSource(longs = { 0, 600_000 })
    void aFieldBothChangedStaysMineInTheFormAndBothAreStored(long ahead) {
        Card base = base(), now = theirs(base, ahead, c -> c.unit = "THEIRS");
        Rebase r = new Rebase(base, form(base, c -> c.unit = "MINE"), NONE, now, T + 4000);
        assertEquals("MINE", r.form.unit);
        assertEquals(1, r.clashes.size());
        Rebase.Clash clash = r.clashes.get(0);
        assertEquals(CardBridge.UNIT, clash.what);
        assertEquals("MINE", clash.mine);
        assertEquals("THEIRS", clash.theirs.get(0).value);
        assertEquals("devB-CS", clash.theirs.get(0).author);
        assertEquals(T + 1000 + ahead, clash.theirs.get(0).time);
        assertTrue(r.open(clash, r.form));
        assertTrue(r.edited);
        Card saved = save(r, now);
        assertEquals(Collections.singletonList(CardBridge.UNIT), saved.conflictingFields());
        assertEquals(set("MINE", "THEIRS"), new TreeSet<>(saved.fieldValues(CardBridge.UNIT)));
        // What other devices make of it is the same as without the reload.
        assertEquals(saved.canonical(), Card.merge(saved, now).canonical());
    }

    @ParameterizedTest @ValueSource(longs = { 0, 600_000 })
    void choosingEitherValueOrTypingAnotherSettlesIt(long ahead) {
        Card base = base(), now = theirs(base, ahead, c -> c.unit = "THEIRS");
        for (String choice : new String[] { "MINE", "THEIRS" }) {
            Rebase r = new Rebase(base, form(base, c -> c.unit = "MINE"), NONE, now, T + 4000);
            r.settle(r.clashes.get(0), r.form, choice);
            assertFalse(r.open(r.clashes.get(0), r.form));
            Card saved = save(r, now);
            assertEquals(Collections.singletonList(choice), saved.fieldValues(CardBridge.UNIT));
        }
        Rebase r = new Rebase(base, form(base, c -> c.unit = "MINE"), NONE, now, T + 4000);
        r.form.unit = "TYPED";
        assertEquals(Collections.singletonList("TYPED"), save(r, now).fieldValues(CardBridge.UNIT));
    }

    @ParameterizedTest @ValueSource(longs = { 0, 600_000 })
    void precedenceAndStatusClashToo(long ahead) {
        Card base = base(), now = theirs(base, ahead, c -> { c.precedence = Tccc.Precedence.URGENT; c.status = Tccc.Status.EVACUATED; });
        CardBridgeTest.Change mine = c -> { c.precedence = Tccc.Precedence.ROUTINE; c.status = Tccc.Status.KIA; };
        Rebase r = new Rebase(base, form(base, mine), NONE, now, T + 4000);
        assertEquals(Tccc.Precedence.ROUTINE, r.form.precedence);
        assertEquals(Tccc.Status.KIA, r.form.status);
        assertEquals(2, r.clashes.size());
        Card saved = save(r, now);
        assertEquals(set("ROUTINE", "URGENT"), new TreeSet<>(saved.conflicting(Card.WHAT_PRECEDENCE)));
        assertEquals(set("KIA", "EVACUATED"), new TreeSet<>(saved.conflicting(Card.WHAT_STATUS)));
        for (Rebase.Clash c : r.clashes) r.settle(c, r.form, c.mine);
        saved = save(r, now);
        assertEquals(Tccc.Precedence.ROUTINE, saved.precedence());
        assertEquals(Tccc.Status.KIA, saved.status());
        assertFalse(saved.conflict(Card.WHAT_PRECEDENCE) || saved.conflict(Card.WHAT_STATUS));
    }

    @Test void whatOnlyOneSideChangedIsNoClash() {
        Card base = base(), now = theirs(base, 0, c -> { c.allergies = "latex"; c.precedence = Tccc.Precedence.URGENT; c.vitals.add(new Vitals(T + 900).pulse(80)); });
        Rebase r = new Rebase(base, form(base, c -> { c.unit = "MINE"; c.vitals.add(new Vitals(T + 950).pulse(99)); }), NONE, now, T + 4000);
        assertTrue(r.clashes.isEmpty());
        assertEquals("MINE", r.form.unit);
        assertEquals("latex", r.form.allergies);
        assertEquals(Tccc.Precedence.URGENT, r.form.precedence);
        assertEquals(3, r.form.vitals.size());
        assertEquals(Arrays.asList(CardBridge.ALLERGIES, Card.WHAT_PRECEDENCE, Entry.VITALS), r.updated);
        Card saved = save(r, now);
        assertTrue(saved.conflictingFields().isEmpty());
        assertEquals(3, CardBridge.project(saved).vitals.size());
        assertEquals("MINE", saved.field(CardBridge.UNIT));
    }

    @Test void theSameValueOnBothSidesIsNoClash() {
        Card base = base(), now = theirs(base, 0, c -> c.unit = "SAME");
        Rebase r = new Rebase(base, form(base, c -> c.unit = "SAME"), NONE, now, T + 4000);
        assertTrue(r.clashes.isEmpty());
        assertEquals(Collections.singletonList("SAME"), save(r, now).fieldValues(CardBridge.UNIT));
    }

    @Test void nothingEditedShowsTheCardAsItIs() {
        Card base = base(), now = theirs(base, 0, c -> c.unit = "THEIRS");
        Rebase r = new Rebase(base, form(base, c -> { }), NONE, now, T + 4000);
        assertFalse(r.edited);
        assertEquals("THEIRS", r.form.unit);
        assertEquals(Collections.singletonList(CardBridge.UNIT), r.updated);
        assertEquals(CardBridgeTest.content(CardBridge.project(now)), CardBridgeTest.content(r.form));
    }

    @Test void aSecondReloadKeepsAnOpenClashAndASettledOne() {
        Card base = base(), now = theirs(base, 0, c -> { c.unit = "THEIRS"; c.name = "THEIR NAME"; });
        Rebase first = new Rebase(base, form(base, c -> { c.unit = "MINE"; c.name = "MY NAME"; }), NONE, now, T + 4000);
        for (Rebase.Clash c : first.clashes) if (c.what.equals(CardBridge.NAME)) first.settle(c, first.form, "MY NAME");
        Card later = CardBridgeTest.edit(now, now, B, T + 4100, c -> c.unit = "THEIRS 2");
        Rebase r = new Rebase(first.seen(first.form), first.form, first.picks(first.form, NONE), later, T + 4200);
        assertEquals(1, r.clashes.size());
        assertEquals(CardBridge.UNIT, r.clashes.get(0).what);
        assertEquals("THEIRS 2", r.clashes.get(0).theirs.get(0).value);
        Card saved = save(r, later);
        assertEquals(Collections.singletonList("MY NAME"), saved.fieldValues(CardBridge.NAME));
        assertEquals(set("MINE", "THEIRS 2"), new TreeSet<>(saved.fieldValues(CardBridge.UNIT)));
        // They took their change back: only mine is left, and there is nothing to ask.
        Card back = CardBridgeTest.edit(now, now, B, T + 4100, c -> c.unit = "MINE");
        assertTrue(new Rebase(first.seen(first.form), first.form, first.picks(first.form, NONE), back, T + 4200).clashes.isEmpty());
    }

    @Test void aPickForAConflictOnTheCardSurvivesAReload() {
        Card base = base();
        Card torn = Card.merge(theirs(base, 0, c -> c.unit = "ONE"), CardBridgeTest.edit(base, base, C, T + 1100, c -> c.unit = "TWO"));
        assertEquals(2, torn.fieldValues(CardBridge.UNIT).size());
        for (String pick : new String[] { "ONE", "TWO" }) {
            Map<String, String> picks = new HashMap<>();
            picks.put(CardBridge.UNIT, pick);
            // Something else arrived: the pick still answers the conflict.
            Card now = CardBridgeTest.edit(torn, torn, B, T + 2000, c -> c.name = "NEW");
            Rebase r = new Rebase(torn, form(torn, c -> { }), picks, now, T + 4000);
            assertTrue(r.clashes.isEmpty());
            assertTrue(r.edited);
            assertEquals(pick, r.form.unit);
            assertEquals(Collections.singletonList(pick), save(r, now).fieldValues(CardBridge.UNIT));
            // Someone settled it another way meanwhile: that is a clash with my pick.
            Card settled = CardBridgeTest.edit(torn, torn, B, T + 2000, c -> c.unit = "THREE");
            r = new Rebase(torn, form(torn, c -> { }), picks, settled, T + 4000);
            assertEquals(1, r.clashes.size());
            assertEquals(set(pick, "THREE"), new TreeSet<>(save(r, settled).fieldValues(CardBridge.UNIT)));
        }
    }

    /** Two others disagree while the user edits too: choosing the value the card shows is still something to save. */
    @Test void choosingTheValueShownStillAnswersAConflictOnTheCard() {
        Card base = base();
        Card now = Card.merge(CardBridgeTest.edit(base, base, B, T + 1000, c -> c.unit = "B-UNIT"), CardBridgeTest.edit(base, base, C, T + 2000, c -> c.unit = "C-UNIT"));
        String shown = CardBridge.project(now).unit;
        Rebase r = new Rebase(base, form(base, c -> c.unit = "MINE"), NONE, now, T + 4000);
        assertFalse(r.answersConflict(r.form));
        r.settle(r.clashes.get(0), r.form, shown);
        assertEquals(CardBridge.held(CardBridge.project(now)), CardBridge.held(r.form));
        assertTrue(r.answersConflict(r.form));
        assertEquals(Collections.singletonList(shown), save(r, now).fieldValues(CardBridge.UNIT));
        // Kept as a draft and opened again, the choice is still there.
        Rebase again = new Rebase(r.seen(r.form), r.form, r.picks(r.form, r.keptPicks()), now, T + 6000);
        assertTrue(again.clashes.isEmpty());
        assertEquals(shown, again.keptPicks().get(CardBridge.UNIT));

        // With one value on the card, choosing it leaves nothing to save.
        Rebase one = new Rebase(base, form(base, c -> c.unit = "MINE"), NONE, theirs(base, 0, c -> c.unit = "THEIRS"), T + 4000);
        one.settle(one.clashes.get(0), one.form, "THEIRS");
        assertFalse(one.answersConflict(one.form));
    }

    /** A card can carry a field only a later version knows, or the position: neither is on the form, the pick alone settles it. */
    @Test void aConflictTheFormDoesNotHoldIsSettledByThePick() {
        for (String what : new String[] { "future", Card.POS }) {
            Card base = base(), one = base.copy(), two = base.copy();
            one.set(B, T + 1000, what, "24.1000000,121.1000000", base);
            two.set(C, T + 2000, what, "24.2000000,121.2000000", base);
            Card torn = Card.merge(one, two);
            assertTrue(torn.conflictingFields().contains(what), what);
            assertEquals(2, Rebase.conflict(torn, what).size());
            Casualty form = CardBridge.project(torn);
            assertFalse(Rebase.onForm(what));
            assertEquals("", Rebase.valueOn(form, what));
            Rebase.putOn(form, what, "24.1000000,121.1000000");
            assertEquals(CardBridge.held(CardBridge.project(torn)), CardBridge.held(form));

            Map<String, String> picks = Rebase.picksOn(form, Collections.singletonMap(what, "24.1000000,121.1000000"));
            assertEquals("24.1000000,121.1000000", picks.get(what));
            // The pick is kept when the card changes, and in a draft opened later.
            Card now = CardBridgeTest.edit(torn, torn, B, T + 3000, c -> c.name = "NEW");
            Rebase r = new Rebase(torn, form, picks, now, T + 4000);
            assertTrue(r.clashes.isEmpty());
            assertEquals(picks, r.keptPicks());
            Card saved = save(r, now);
            assertEquals(Collections.singletonList("24.1000000,121.1000000"), saved.fieldValues(what));
            assertFalse(saved.conflictingFields().contains(what));
            // Left alone, both values stay.
            assertEquals(2, save(new Rebase(torn, form, NONE, now, T + 4000), now).fieldValues(what).size());
        }
        assertTrue(Rebase.onForm(CardBridge.UNIT) && Rebase.onForm(Card.WHAT_STATUS) && Rebase.onForm(Card.WHAT_PRECEDENCE));
    }

    @Test void bothNotesCanBeKept() {
        Card base = base(), now = theirs(base, 0, c -> c.notes = "found prone, airway clear");
        Rebase r = new Rebase(base, form(base, c -> c.notes = "found prone, cold"), NONE, now, T + 4000);
        assertEquals("found prone, cold\n, airway clear", r.clashes.get(0).both());
        r.settle(r.clashes.get(0), r.form, r.clashes.get(0).both());
        assertEquals(1, save(r, now).fieldValues(CardBridge.NOTES).size());
        now = theirs(base, 0, c -> c.notes = "other");
        r = new Rebase(base, form(base, c -> c.notes = "mine"), NONE, now, T + 4000);
        assertEquals("mine\nother", r.clashes.get(0).both());
    }

    @ParameterizedTest @ValueSource(longs = { 0, 600_000 })
    void myBurnedAreaIsKeptAndTheirsIsNamed(long ahead) {
        Card base = base(), now = theirs(base, ahead, c -> c.tbsaEstimate = 30);
        Rebase r = new Rebase(base, form(base, c -> c.tbsaEstimate = 12), NONE, now, T + 4000);
        assertEquals(12, r.form.tbsaEstimate, 0);
        assertEquals("30", r.otherTbsa.get(0).value);
        assertEquals(12, CardBridge.project(save(r, now)).tbsaEstimate, 0);
    }

    @Test void everyItemCanBePutBackOnACasualty() {
        Casualty from = CardBridgeTest.legacy(), to = new Casualty();
        from.sex = "F"; from.status = Tccc.Status.EVACUATED;
        List<String> items = new java.util.ArrayList<>(CardBridge.fieldsOf(from).keySet());
        items.add(Card.WHAT_STATUS); items.add(Card.WHAT_PRECEDENCE);
        for (String f : items) CardBridge.setValue(to, f, CardBridge.value(from, f));
        for (String f : items) assertEquals(CardBridge.value(from, f), CardBridge.value(to, f), f);
    }
}
