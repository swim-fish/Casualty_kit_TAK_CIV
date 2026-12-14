package io.github.vipersq.casualtykit.core.crdt;

import static io.github.vipersq.casualtykit.core.crdt.CardBridgeTest.A;
import static io.github.vipersq.casualtykit.core.crdt.CardBridgeTest.B;
import static io.github.vipersq.casualtykit.core.crdt.CardBridgeTest.T;
import static io.github.vipersq.casualtykit.core.crdt.CardBridgeTest.edit;
import static io.github.vipersq.casualtykit.core.crdt.CardBridgeTest.legacy;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Treatment;
import io.github.vipersq.casualtykit.core.Vitals;

/** Correcting the time of a vitals or treatment record, on one device and on several. */
class CardRetimeTest {
    static final long MIN = 60_000L;

    /** A card A wrote: one set of vitals and one tourniquet, both at T. */
    static Card written() {
        Casualty c = new Casualty();
        c.uid = "CASKIT-E2E-RETIME";
        c.vitals.add(new Vitals(T).pulse(120));
        c.treatments.add(new Treatment(T, Tccc.March.M, Treatment.TQ_EXTREMITY, "L leg"));
        Card card = new Card(c.uid);
        CardBridge.applyEdit(card, new Card(c.uid), c, A, "MEDIC-A", T + 1000);
        return card;
    }

    static Card retimeVitals(Card card, String dev, long to, long now) {
        return edit(card, card, dev, now, c -> c.vitals.get(0).time = to);
    }

    @Test void aCorrectedTimeReplacesTheRecordAndNamesTheOneItCorrects() {
        Card a = written();
        Entry before = a.live(Entry.VITALS).get(0);
        Card b = retimeVitals(a, B, T - 10 * MIN, T + 5000);

        List<Entry> live = b.live(Entry.VITALS);
        assertEquals(1, live.size());
        Entry now = live.get(0);
        assertEquals(T - 10 * MIN, now.time);
        assertEquals(before.id(), b.correctedFrom(now).id());
        assertEquals(before.id(), b.original(now).id());
        assertTrue(b.isRetimed(before));
        assertEquals(1, b.voided(Entry.VITALS).size());
        // Written by A, corrected by B: both can be told apart.
        assertEquals("MEDIC-A", CardBridge.author(b, b.original(now)));
        assertEquals(B + "-CS", CardBridge.author(b, now));
        // The row on the screen still finds its record.
        assertEquals(now.id(), CardBridge.entryOf(b, CardBridge.project(b).vitals.get(0)).id());
        // Treatments are corrected the same way and nothing else moves.
        Card t = edit(b, b, B, T + 6000, c -> c.treatments.get(0).time = T - 20 * MIN);
        assertEquals(T - 20 * MIN, t.live(Entry.TX).get(0).time);
        assertEquals(1, t.live(Entry.TX).size());
        assertTrue(t.isRetimed(t.voided(Entry.TX).get(0)));
        assertEquals(1, t.live(Entry.VITALS).size());
    }

    @Test void aCorrectionSurvivesTheCodecAndAMerge() {
        Card a = written();
        Card b = retimeVitals(a, B, T - 10 * MIN, T + 5000);
        Card decoded = CardCodec.decode(CardCodec.encode(b));
        assertEquals(b, decoded);
        Card ab = Card.merge(a, decoded), ba = Card.merge(decoded, a);
        assertEquals(ab, ba);
        assertEquals(1, ab.live(Entry.VITALS).size());
        assertEquals(T - 10 * MIN, ab.live(Entry.VITALS).get(0).time);
    }

    @Test void removingARecordIsNotACorrection() {
        Card a = written();
        Card b = edit(a, a, B, T + 5000, c -> { c.vitals.clear(); c.vitals.add(new Vitals(T + 2000).pulse(90)); });
        Entry gone = b.voided(Entry.VITALS).get(0);
        assertFalse(b.isRetimed(gone));
        assertNull(b.correctedFrom(b.live(Entry.VITALS).get(0)));
    }

    @Test void twoCorrectionsOfTheSameRecordLeaveOneTheSameEverywhere() {
        Card base = written();
        Card a = retimeVitals(base, A, T - 5 * MIN, T + 5000);
        Card b = retimeVitals(base, B, T - 15 * MIN, T + 7000);
        Card ab = Card.merge(a, b), ba = Card.merge(b, a);
        assertEquals(ab, ba);
        List<Entry> live = ab.live(Entry.VITALS);
        assertEquals(1, live.size());
        // B wrote its correction later.
        assertEquals(T - 15 * MIN, live.get(0).time);
        assertEquals(1, CardBridge.project(ab).vitals.size());
        // Correcting it again settles it for everyone.
        Card c = retimeVitals(ab, A, T - 8 * MIN, T + 9000);
        Card all = Card.merge(Card.merge(a, b), c);
        assertEquals(1, all.live(Entry.VITALS).size());
        assertEquals(T - 8 * MIN, all.live(Entry.VITALS).get(0).time);
    }

    @Test void aCorrectionArrivingWhileTheScreenIsOpenIsNotCountedTwice() {
        Card base = written();
        // B corrects the record; it reaches A while A's screen still shows the card as it was.
        Card fromB = retimeVitals(base, B, T - 15 * MIN, T + 5000);
        Card storedAtA = Card.merge(base, fromB);
        Card savedAtA = edit(storedAtA, base, A, T + 7000, c -> c.vitals.get(0).time = T - 5 * MIN);
        Card both = Card.merge(savedAtA, fromB);
        assertEquals(both, Card.merge(fromB, savedAtA));
        assertEquals(1, both.live(Entry.VITALS).size());
        assertEquals(T - 5 * MIN, both.live(Entry.VITALS).get(0).time);
        assertEquals(1, CardBridge.project(both).vitals.size());
    }

    @Test void aTimeFromAnOlderVersionCorrectedAndPutBackStays() {
        Card card = CardBridge.fromLegacy(legacy());
        long was = card.live(Entry.VITALS).get(0).time;
        assertNull(card.live(Entry.VITALS).get(0).dot);
        Card moved = retimeVitals(card, A, was - 10 * MIN, T + 5000);
        Card back = retimeVitals(moved, A, was, T + 6000);
        List<Entry> live = back.live(Entry.VITALS);
        assertEquals(1, live.size());
        assertEquals(was, live.get(0).time);
        assertNotNull(live.get(0).dot);
        assertNull(back.voidOf(live.get(0)));
        assertEquals(1, CardBridge.project(back).vitals.size());
    }

    @Test void anOlderVersionStillHoldingTheOldTimeDoesNotBringItBack() {
        Card a = written();
        Casualty old = CardBridge.project(a);
        Card b = retimeVitals(a, B, T - 10 * MIN, T + 5000);
        // A 0.6.1 device sends the casualty as it held it before the correction.
        old.rev = 1; old.updated = T + 2000;
        CardBridge.absorb(b, old);
        assertEquals(1, b.live(Entry.VITALS).size());
        assertEquals(T - 10 * MIN, b.live(Entry.VITALS).get(0).time);
        // And one that took the correction over sends it back without doubling it.
        Casualty updated = CardBridge.project(b);
        CardBridge.absorb(b, updated);
        assertEquals(1, CardBridge.project(b).vitals.size());
    }
}
