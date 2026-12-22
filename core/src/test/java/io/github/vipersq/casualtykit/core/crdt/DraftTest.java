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
import io.github.vipersq.casualtykit.core.Injury;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Treatment;
import io.github.vipersq.casualtykit.core.Vitals;
import io.github.vipersq.casualtykit.core.store.Draft;

/** Edits kept and taken up again later must do what they would have done without the break. */
class DraftTest {
    static final long T = CardBridgeTest.T;
    static final Map<String, String> NONE = Collections.emptyMap();

    static Draft keep(Card base, Casualty form, Map<String, String> picks) {
        return new Draft(base.uid, CardCot.toCot(base, 0, 0), Draft.textOf(form), Draft.decode(Draft.encode(picks)), false, T, T);
    }
    static Rebase open(Draft d, Card now) { return new Rebase(d.baseCard(), d.casualty(), d.picks, now, T + 90_000); }
    static Card save(Rebase r, Card stored) {
        Card out = stored.copy();
        CardBridge.applyEdit(out, r.seen(r.form), r.form, "devA", "MEDIC-A", T + 5000, r.picks(r.form, r.keptPicks()));
        return out;
    }
    static final CardBridgeTest.Change EDIT = c -> {
        c.unit = "\u7B2C\u4E00\u6392 <A&B> \"x\""; c.notes = "line 1\nline 2"; c.precedence = Tccc.Precedence.URGENT;
        c.timeOfInjury = 0; c.mechanisms.add(Tccc.Mechanism.BURN); c.mechanismOther = "a|b"; c.tbsaEstimate = 12.5;
        c.vitals.add(new Vitals(T + 700).pulse(120)); c.treatments.remove(0);
        c.treatments.add(new Treatment(T + 800, Tccc.March.M, Treatment.TQ_EXTREMITY, "L leg"));
        c.injuries.add(new Injury("Chest", "GSW").at("FRONT", 0.51234f, 0.3f));
    };

    @Test void aKeptFormReadsBackTheSame() {
        Card base = RebaseTest.base();
        Casualty form = RebaseTest.form(base, EDIT);
        int rev = form.rev; long updated = form.updated; String editor = form.editor;
        Draft d = keep(base, form, NONE);
        assertEquals(d.form, Draft.textOf(d.casualty()));
        assertEquals(base.canonical(), d.baseCard().canonical());
        // Making the text leaves the form as it was.
        assertEquals(rev, form.rev); assertEquals(updated, form.updated); assertEquals(editor, form.editor);
        assertEquals("line 1\nline 2", d.casualty().notes);
    }

    @Test void theTextTellsAnEditFromNone() {
        Card base = RebaseTest.base();
        String was = CardBridge.held(CardBridge.project(base));
        assertEquals(was, CardBridge.held(CardBridge.project(base.copy())));
        // Every single thing a screen can change shows.
        CardBridgeTest.Change[] edits = { c -> c.rosterId = "X", c -> c.name = "X", c -> c.unit = "X", c -> c.allergies = "X", c -> c.bloodType = "X",
                c -> c.sex = "F", c -> { c.nationality = Tccc.Nationality.EPW; c.country = ""; }, c -> c.country = "JP", c -> c.patientType = Tccc.PatientType.AMBULATORY,
                c -> c.timeOfInjury = 1, c -> c.mechanisms.clear(), c -> c.mechanismOther = "X", c -> c.notes = "X", c -> c.firstResponder = "X",
                c -> c.incident = "X", c -> c.status = Tccc.Status.KIA, c -> c.precedence = Tccc.Precedence.ROUTINE, c -> c.tbsaEstimate = 3,
                c -> c.vitals.clear(), c -> c.vitals.get(0).time++, c -> c.treatments.clear(), c -> c.treatments.get(0).time++,
                c -> c.injuries.remove(0), c -> c.injuries.remove(1), c -> c.injuries.add(new Injury("Chest", "GSW")) };
        for (int i = 0; i < edits.length; i++) {
            Casualty form = RebaseTest.form(base, edits[i]);
            assertNotEquals(was, CardBridge.held(form), "edit " + i);
            // And is still there when the draft is read back.
            assertEquals(CardBridge.held(form), CardBridge.held(keep(base, form, NONE).casualty()), "edit " + i);
        }
    }

    @Test void savedLaterIsAsSavedAtOnce() {
        Card base = RebaseTest.base();
        Casualty form = RebaseTest.form(base, EDIT);
        Card atOnce = base.copy();
        CardBridge.applyEdit(atOnce, base, form, "devA", "MEDIC-A", T + 5000);
        Rebase r = open(keep(base, form, NONE), base);
        assertTrue(r.edited);
        assertTrue(r.clashes.isEmpty() && r.updated.isEmpty());
        assertEquals(Draft.textOf(CardBridge.project(atOnce)), Draft.textOf(CardBridge.project(save(r, base))));
    }

    @ParameterizedTest @ValueSource(longs = { 0, 600_000 })
    void aCardChangedMeanwhileAsksOnOpening(long ahead) {
        Card base = RebaseTest.base(), now = RebaseTest.theirs(base, ahead, c -> { c.unit = "THEIRS"; c.allergies = "latex"; });
        Draft d = keep(base, RebaseTest.form(base, c -> { c.unit = "MINE"; c.notes = "note"; }), NONE);
        Rebase r = open(d, now);
        assertEquals(1, r.clashes.size());
        assertEquals("latex", r.form.allergies);
        assertEquals("note", r.form.notes);
        // Left open and kept again, now from the card with their value: it still asks.
        assertEquals(Collections.singleton(CardBridge.UNIT), r.openOn(r.form));
        Rebase again = open(keep(r.seen(r.form), r.form, r.picks(r.form, r.keptPicks())), now);
        assertEquals(1, again.clashes.size());
        assertEquals(new TreeSet<>(Arrays.asList("MINE", "THEIRS")), new TreeSet<>(save(again, now).fieldValues(CardBridge.UNIT)));
        // Settled and kept: it does not ask again, and the choice is what is saved.
        for (String choice : new String[] { "MINE", "THEIRS" }) {
            Rebase s = open(d, now);
            s.settle(s.clashes.get(0), s.form, choice);
            assertTrue(s.openOn(s.form).isEmpty());
            Rebase later = open(keep(s.seen(s.form), s.form, s.picks(s.form, s.keptPicks())), now);
            assertTrue(later.clashes.isEmpty());
            assertEquals(choice, later.form.unit);
            assertEquals(Collections.singletonList(choice), save(later, now).fieldValues(CardBridge.UNIT));
        }
    }

    @Test void aPickForAStoredConflictIsKept() {
        Card base = RebaseTest.base();
        Card torn = Card.merge(CardBridgeTest.edit(base, base, "devB", T + 1000, c -> { c.unit = "B"; c.precedence = Tccc.Precedence.URGENT; }),
                CardBridgeTest.edit(base, base, "devC", T + 2000, c -> { c.unit = "C"; c.precedence = Tccc.Precedence.ROUTINE; }));
        for (String unit : new String[] { "B", "C" }) for (String prec : new String[] { "URGENT", "ROUTINE" }) {
            Map<String, String> picks = new HashMap<>();
            picks.put(CardBridge.UNIT, unit); picks.put(Card.WHAT_PRECEDENCE, prec);
            Casualty form = CardBridge.project(torn);
            for (Map.Entry<String, String> p : picks.entrySet()) Rebase.putOn(form, p.getKey(), p.getValue());
            Rebase r = open(keep(torn, form, Rebase.picksOn(form, picks)), torn);
            assertTrue(r.clashes.isEmpty());
            assertTrue(r.edited);
            assertEquals(picks, r.keptPicks());
            Card saved = save(r, torn);
            assertEquals(Collections.singletonList(unit), saved.fieldValues(CardBridge.UNIT));
            assertFalse(saved.conflict(Card.WHAT_PRECEDENCE));
            assertEquals(prec, saved.precedence().name());
        }
    }

    @Test void aValueChosenAfterAPickCounts() {
        Card base = RebaseTest.base();
        Card torn = Card.merge(CardBridgeTest.edit(base, base, "devB", T + 1000, c -> c.unit = "B"),
                CardBridgeTest.edit(base, base, "devC", T + 2000, c -> c.unit = "C"));
        // B picked, then C, the value first shown, typed over it.
        Casualty form = CardBridge.project(torn);
        assertEquals("C", form.unit);
        Card saved = torn.copy();
        CardBridge.applyEdit(saved, torn, form, "devA", "", T + 5000, Rebase.picksOn(form, Collections.singletonMap(CardBridge.UNIT, "B")));
        assertEquals(Collections.singletonList("C"), saved.fieldValues(CardBridge.UNIT));
    }

    @Test void aConflictSaysWhoWroteEachValueAndWhen() {
        Card base = RebaseTest.base();
        assertTrue(Rebase.conflict(base, CardBridge.UNIT).isEmpty());
        assertTrue(Rebase.conflict(base, Card.WHAT_STATUS).isEmpty());
        Card torn = Card.merge(CardBridgeTest.edit(base, base, "devB", T + 1000, c -> { c.unit = "B"; c.status = Tccc.Status.KIA; }),
                CardBridgeTest.edit(base, base, "devC", T + 2000, c -> { c.unit = "C"; c.status = Tccc.Status.EVACUATED; }));
        for (String what : new String[] { CardBridge.UNIT, Card.WHAT_STATUS }) {
            List<Rebase.Theirs> v = Rebase.conflict(torn, what);
            assertEquals(2, v.size());
            for (Rebase.Theirs t : v) {
                boolean b = t.value.equals("B") || t.value.equals("KIA");
                assertEquals(b ? "devB-CS" : "devC-CS", t.author);
                assertEquals(b ? T + 1000 : T + 2000, t.time);
            }
        }
    }

    @Test void picksOfAnyTextReadBack() {
        Map<String, String> picks = new HashMap<>();
        picks.put("notes", "3:abc\n\u4F60,=|"); picks.put("unit", "");
        assertEquals(picks, Draft.decode(Draft.encode(picks)));
        assertTrue(Draft.decode("").isEmpty());
        for (String bad : new String[] { "4:unit", "4:un", "x", "-1:", "4:unit9:a" })
            assertThrows(IllegalArgumentException.class, () -> Draft.decode(bad), bad);
    }

    @Test void aCardNeverSavedNeedsNoBase() {
        Casualty c = new Casualty();
        c.unit = "NEW";
        Draft d = new Draft(c.uid, "", Draft.textOf(c), NONE, true, T, T);
        assertEquals(0, d.baseCard().size());
        assertEquals(c.uid, d.casualty().uid);
        assertEquals("NEW", d.shown().unit);
        assertSame(d.shown(), d.shown());
        assertThrows(IllegalStateException.class, () -> new Draft("CASKIT-OTHER", "", d.form, NONE, true, T, T).casualty());
    }
}
