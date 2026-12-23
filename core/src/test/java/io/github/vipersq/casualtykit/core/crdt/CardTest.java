package io.github.vipersq.casualtykit.core.crdt;

import static io.github.vipersq.casualtykit.core.crdt.Card.attrs;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import io.github.vipersq.casualtykit.core.Tccc;

/** The overwrite scenarios of the sync assessment, as fixed cases on two or three devices. */
class CardTest {
    static final String A = "devA", B = "devB", C = "devC";
    static final long T = 1765332900000L;

    /** A card created on A, with a first assessment, that every device has received. */
    static Card shared() {
        Card c = new Card("TWEMS-1");
        c.set(A, T, "name", "LIN");
        c.assess(A, T, Card.WHAT_STATUS, "ACTIVE");
        c.assess(A, T, Card.WHAT_PRECEDENCE, "PRIORITY");
        c.setPosition(A, T, 25.033964, 121.564468);
        return c;
    }
    static Entry vitals(Card c, String dev, long t, String hr) { return c.add(dev, t, Entry.VITALS, attrs("hr", hr)); }

    /** Both devices send their card to the other, as a server or the mesh would deliver them. */
    static Card[] exchange(Card a, Card b) { return new Card[] { Card.merge(a, b), Card.merge(b, a) }; }

    @Test void scenario1_twoDevicesEditFromTheSameVersion() {
        Card a = shared(), b = shared();
        vitals(a, A, T + 60_000, "118"); vitals(a, A, T + 120_000, "124");
        b.add(B, T + 90_000, Entry.TX, attrs("group", "M", "code", "TQ-EXTREMITY", "detail", "L leg"));
        vitals(b, B, T + 100_000, "121");
        a.set(A, T + 130_000, "blood", "O+");
        b.set(B, T + 140_000, "blood", "A+");
        Card[] m = exchange(a, b);
        assertEquals(m[0], m[1]);
        assertEquals(3, m[0].live(Entry.VITALS).size());
        assertEquals(1, m[0].live(Entry.TX).size());
        assertEquals(2, m[0].fieldValues("blood").size(), "both blood types are kept for a person to settle");
        assertEquals("A+", m[0].field("blood"), "every device shows the later one meanwhile");
        // Someone who sees both writes the field again; that settles it everywhere.
        m[1].set(B, T + 200_000, "blood", "O+");
        Card settled = Card.merge(m[0], m[1]);
        assertEquals(1, settled.fieldValues("blood").size());
        assertEquals("O+", settled.field("blood"));
    }

    @Test void aCardWithTheLastPossibleCounterCanStillBeEdited() {
        Card a = shared(), b = a.copy();
        // Someone sends the card with no counter left for A, nor for A's first spare id.
        b.sawUpTo(A, Long.MAX_VALUE); b.sawUpTo(A + "-2", Long.MAX_VALUE);
        a = Card.merge(a, CardCodec.decode(CardCodec.encode(b)));
        Entry first = vitals(a, A, T + 60_000, "118"), second = vitals(a, A, T + 70_000, "120");
        a.set(A, T + 80_000, "blood", "O+");
        a.callsign(A, "MEDIC-1");
        assertEquals(new Dot(A + "-3", 1), first.dot);
        assertEquals(new Dot(A + "-3", 2), second.dot);
        assertEquals("MEDIC-1", a.callsignOf(first.dot.device));
        // The edits survive storing and sending, and reach a device that had the same card.
        Card stored = CardCodec.decode(CardCodec.encode(a));
        assertEquals(a, stored);
        Card m = Card.merge(b, stored);
        assertEquals(m, Card.merge(stored, b));
        assertEquals(second, m.entries.get(second.id()));
        assertEquals("O+", m.field("blood"));
    }

    @Test void theLastCounterItselfIsUsedOnce() {
        Card a = shared();
        a.sawUpTo(A, Long.MAX_VALUE - 1);
        assertEquals(new Dot(A, Long.MAX_VALUE), vitals(a, A, T + 60_000, "118").dot);
        assertEquals(new Dot(A + "-2", 1), vitals(a, A, T + 70_000, "120").dot);
    }

    @Test void scenario2_updateArrivesWhileTheCardIsBeingEdited() {
        Card a = shared(), b = shared();
        b.add(B, T + 60_000, Entry.TX, attrs("group", "C", "code", "TXA"));
        // A's screen is open. B's update arrives and is merged into A's store; A's edits are then
        // applied to the card as stored, not to the copy the screen opened on.
        a = Card.merge(a, b);
        a.set(A, T + 90_000, "allergies", "penicillin");
        vitals(a, A, T + 95_000, "110");
        Card[] m = exchange(a, b);
        assertEquals(m[0], m[1]);
        assertEquals(1, m[1].live(Entry.TX).size());
        assertEquals("penicillin", m[1].field("allergies"));
        assertEquals(1, m[1].live(Entry.VITALS).size());
    }

    @Test void scenario3_editAfterMissingUpdates() {
        Card a = shared(), b = shared();
        vitals(b, B, T + 60_000, "118"); vitals(b, B, T + 120_000, "122"); b.set(B, T + 130_000, "unit", "2-BN");
        // A was offline and never saw any of that.
        a.add(A, T + 200_000, Entry.NOTE, attrs("v", "moved to CCP"));
        Card[] m = exchange(a, b);
        assertEquals(m[0], m[1]);
        assertEquals(2, m[0].live(Entry.VITALS).size());
        assertEquals("2-BN", m[0].field("unit"));
        assertEquals(1, m[0].live(Entry.NOTE).size());
    }

    @Test void scenario4_nineLineDoesNotUndoWhatHappenedMeanwhile() {
        Card a = shared(), b = shared();
        vitals(b, B, T + 60_000, "130");
        b.assess(B, T + 70_000, Card.WHAT_STATUS, "EVACUATED");
        // A sends a 9-line without having seen B's update: an automatic EVAC_REQUESTED.
        assertNotNull(a.assessAuto(A, T + 80_000, Tccc.Status.EVAC_REQUESTED));
        Card[] m = exchange(a, b);
        assertEquals(m[0], m[1]);
        assertEquals(1, m[0].live(Entry.VITALS).size());
        assertEquals(Tccc.Status.EVACUATED, m[0].status(), "a person's assessment beats a concurrent automatic one");
        assertFalse(m[0].conflict(Card.WHAT_STATUS));
        // Had A seen B's update first, the 9-line would not have added anything.
        assertNull(m[0].assessAuto(A, T + 90_000, Tccc.Status.EVAC_REQUESTED));
    }

    @Test void scenario7_aVoidedCardStaysVoidedAndKeepsLateRecords() {
        Card a = shared(), b = shared();
        a.voidCard(A, T + 60_000, "duplicate");
        vitals(b, B, T + 70_000, "99");
        Card[] m = exchange(a, b);
        assertEquals(m[0], m[1]);
        assertTrue(m[1].isVoided());
        assertEquals(1, m[1].live(Entry.VITALS).size());
    }

    @Test void removingACardFromARequestDoesNotBeatAPersonsAssessment() {
        Card a = shared();
        Entry requested = a.assessAuto(A, T + 10_000, Tccc.Status.EVAC_REQUESTED);
        Card b = a.copy();
        assertEquals(Tccc.Status.EVAC_REQUESTED, b.status());
        assertNotNull(a.revertAuto(A, T + 60_000, requested.id()));
        assertEquals(Tccc.Status.ACTIVE, a.status());
        b.assess(B, T + 50_000, Card.WHAT_STATUS, "EVACUATED");
        Card[] m = exchange(a, b);
        assertEquals(m[0], m[1]);
        assertEquals(Tccc.Status.EVACUATED, m[0].status());
        assertNull(m[0].revertAuto(A, T + 70_000, requested.id()), "the automatic assessment is no longer in force");
    }

    @Test void aCardAnotherRequestStillListsStaysRequested() {
        Card a = shared(), b = shared();
        Entry first = a.assessAuto(A, T + 10_000, Tccc.Status.EVAC_REQUESTED);
        b.assessAuto(B, T + 20_000, Tccc.Status.EVAC_REQUESTED);
        Card m = Card.merge(a, b);
        m.revertAuto(A, T + 30_000, first.id());
        assertEquals(Tccc.Status.EVAC_REQUESTED, m.status());
    }

    @Test void anAutomaticStatusDoesNotSettleAConflictBetweenPeople() {
        Card a = shared(), b = shared();
        a.assess(A, T + 60_000, Card.WHAT_STATUS, "ACTIVE");
        b.assess(B, T + 50_000, Card.WHAT_STATUS, "EVACUATED");
        Card m = Card.merge(a, b);
        assertTrue(m.conflict(Card.WHAT_STATUS));
        assertEquals(Tccc.Status.ACTIVE, m.status());
        m.assessAuto(C, T + 90_000, Tccc.Status.EVAC_REQUESTED);
        assertTrue(m.conflict(Card.WHAT_STATUS), "sending a 9-line must not decide between two people");
        assertEquals(Tccc.Status.ACTIVE, m.status());
    }

    @Test void freeTextKeepsLineBreaksTabsAndOuterSpaces() {
        String text = " line1\nline2\tx\r\n end ";
        Card a = shared();
        Entry note = a.add(A, T, Entry.NOTE, attrs("v", text));
        a.set(A, T, "notes", text);
        Card b = CardCodec.decode(CardCodec.encode(a));
        assertEquals(a, b);
        assertEquals(text, b.live(Entry.NOTE).get(0).get("v"));
        assertEquals(text, b.field("notes"));
        assertEquals(note.hash(), b.live(Entry.NOTE).get(0).hash());
    }

    @Test void aCallsignTravelsOnlyWithADeviceThatEdited() {
        Card a = shared();
        a.callsign(C, "NEVER-EDITED");
        a.callsign(A, "MEDIC-1");
        assertEquals(a, CardCodec.decode(CardCodec.encode(a)));
        assertEquals("MEDIC-1", a.callsignOf(A));
    }

    @Test void aWrongClockDoesNotDecideWhoIsNewer() {
        Card a = shared(), b = shared();
        b.set(B, T + 6 * 3_600_000L, "blood", "A+");     // B's clock runs six hours fast
        a = Card.merge(a, b);
        a.set(A, T + 60_000, "blood", "O+");              // A saw B's value and corrects it
        Card[] m = exchange(a, b);
        assertEquals(m[0], m[1]);
        assertEquals(1, m[0].fieldValues("blood").size());
        assertEquals("O+", m[0].field("blood"));
    }

    @Test void concurrentPrecedenceShowsTheMoreUrgentAndIsFlagged() {
        Card a = shared(), b = shared();
        a.assess(A, T + 60_000, Card.WHAT_PRECEDENCE, "ROUTINE");
        b.assess(B, T + 50_000, Card.WHAT_PRECEDENCE, "URGENT");
        Card m = Card.merge(a, b);
        assertEquals(Tccc.Precedence.URGENT, m.precedence());
        assertTrue(m.conflict(Card.WHAT_PRECEDENCE));
        m.assess(C, T + 90_000, Card.WHAT_PRECEDENCE, "PRIORITY");
        assertEquals(Tccc.Precedence.PRIORITY, m.precedence());
        assertFalse(m.conflict(Card.WHAT_PRECEDENCE));
    }

    @Test void voidingAnAssessmentBringsBackTheOneItReplaced() {
        Card a = shared();
        Entry wrong = a.assess(A, T + 60_000, Card.WHAT_STATUS, "DECEASED");
        assertEquals(Tccc.Status.DECEASED, a.status());
        a.voidEntry(B, T + 90_000, wrong.id(), "entry-error");
        assertEquals(Tccc.Status.ACTIVE, a.status());
        assertEquals(1, a.voidedEntries().size());
    }

    @Test void concurrentBurnAssessmentsOfOneRegionAreBothKept() {
        Card a = shared();
        a.burn(A, T, "R forearm", "1.5", "PARTIAL");
        Card b = a.copy();
        a.burn(A, T + 60_000, "R forearm", "0.75", "FULL");
        b.burn(B, T + 70_000, "R forearm", "3", null);
        b.burn(B, T + 80_000, "L hand", "1", "PARTIAL");
        Card[] m = exchange(a, b);
        assertEquals(m[0], m[1]);
        assertEquals(2, m[0].burns().get("R forearm").size());
        assertEquals(1, m[0].burns().get("L hand").size());
        m[0].burn(A, T + 120_000, "R forearm", "2", "FULL");
        assertEquals(1, m[0].burns().get("R forearm").size());
    }

    @Test void aMoveOnADeviceWithoutThePluginIsOneObservationEverywhere() {
        Card a = shared(), b = shared();
        // Both receive the same event from the stock device: the card unchanged, the marker moved.
        assertTrue(CardBridge.observeMove(a, 25.03412, 121.56501));
        assertTrue(CardBridge.observeMove(b, 25.03412, 121.56501));
        assertFalse(CardBridge.observeMove(a, 25.03412, 121.56501), "seen once, the move is the card's position");
        Card m = Card.merge(a, b);
        assertEquals(shared().size() + 1, m.size());
        assertEquals("25.0341200,121.5650100", m.position());
        assertEquals(shared().versionVector(), m.versionVector(), "an observation is not an edit by either device");
        m.setPosition(B, T + 90_000, 25.04, 121.57);
        assertEquals("25.0400000,121.5700000", m.position());
        assertEquals(1, m.fieldValues(Card.POS).size());
    }

    @Test void twoRecordsUnderOneDotGiveTheSameResultOnEveryDevice() {
        // A device that lost its card and its counter writes a second record under a used dot.
        Card a = new Card("TWEMS-1"), b = new Card("TWEMS-1");
        vitals(a, A, T, "100");
        vitals(b, A, T, "140");
        assertEquals(Card.merge(a, b), Card.merge(b, a));
        assertEquals(1, Card.merge(a, b).size());
    }

    @Test void codecRoundTripsAndIgnoresAttributeAndElementOrder() {
        Card a = shared();
        vitals(a, A, T + 60_000, "118");
        Entry v = vitals(a, B, T + 61_000, "119");
        a.voidEntry(B, T + 62_000, v.id(), "entry-error");
        a.set(B, T + 63_000, "notes", "a < b & \"c\" 傷患");
        a.observeField(Card.POS, T + 64_000, "25.1000000,121.6000000");
        Card b = a.copy();
        b.set(C, T + 65_000, "name", "LIN, M");
        a.set(A, T + 66_000, "name", "LIN M");
        a = Card.merge(a, b);
        String xml = CardCodec.encode(a);
        assertEquals(a, CardCodec.decode(xml));
        assertEquals(xml, CardCodec.encode(CardCodec.decode(xml)));
        assertEquals(a, CardCodec.decode("<event uid='TWEMS-1'><detail><remarks>x</remarks>" + xml + "</detail></event>"));

        String shuffled = "<__casualtykit_crdt uid='TWEMS-9' v='2'>"
                + "<vitals hr='90' t='5' d='devB:1'/><f v='O+' t='7' d='devA:2' n='blood'/>"
                + "<vv><d n='1' id='devB'/><d n='2' id='devA'/></vv><tx code='TXA' d='devA:1' t='6'/></__casualtykit_crdt>";
        String ordered = "<__casualtykit_crdt v='2' uid='TWEMS-9'><vv><d id='devA' n='2'/><d id='devB' n='1'/></vv>"
                + "<f n='blood' d='devA:2' t='7' v='O+'/><tx d='devA:1' t='6' code='TXA'/><vitals d='devB:1' t='5' hr='90'/></__casualtykit_crdt>";
        assertEquals(CardCodec.decode(ordered), CardCodec.decode(shuffled));
    }

    @Test void codecRefusesNewerVersionsAndHostileInput() {
        assertNull(CardCodec.decode("<__casualtykit_crdt v='3' uid='x'/>"), "a newer card is neither merged nor sent on");
        assertNull(CardCodec.decode("<__casualtykit_crdt v='2'/>"));
        assertNull(CardCodec.decode("not xml"));
        assertNull(CardCodec.decode("<event uid='x'><detail><__casualtykit v='1'/></detail></event>"));
        assertNull(CardCodec.decode("<!DOCTYPE e [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><__casualtykit_crdt v='2' uid='x'><f n='a' d='d:1' t='1' v='&x;'/></__casualtykit_crdt>"));
        Card c = CardCodec.decode("<__casualtykit_crdt v='2' uid='x'><vitals d='nodot' hr='1'/><f n='a' d='bad' v='1'/><vitals d='devA:3' t='z' hr='2'/></__casualtykit_crdt>");
        assertNotNull(c);
        assertEquals(1, c.size());
        assertTrue(c.seen(new Dot("devA", 3)), "a card has seen its own records even when its vector says less");
    }
}
