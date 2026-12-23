package io.github.vipersq.casualtykit.core.store;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;

import org.junit.jupiter.api.Test;

import io.github.vipersq.casualtykit.core.Burns;
import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Injury;
import io.github.vipersq.casualtykit.core.Photo;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Treatment;
import io.github.vipersq.casualtykit.core.Vitals;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;

/** A summary must read back as exactly the casualty and handover facts it was made from. */
class SummaryTest {
    static final long T = 1765332900000L;

    /** A casualty with every field away from its default, odd text included. */
    static Casualty full() {
        Casualty c = new Casualty();
        c.uid = "CASKIT-11111111-2222-3333-4444-555555555555";
        c.rev = 4; c.updated = T; c.editor = "OLD-1"; c.incident = "EX-2026";
        c.lat = 25.033964; c.lon = 121.564468; c.hae = 62.4;
        c.rosterId = "LM1234"; c.name = "LIN 林 \"x\" 12:3 -"; c.unit = "2-BN"; c.allergies = "penicillin\nlatex"; c.bloodType = "O+"; c.sex = Casualty.FEMALE;
        c.nationality = Tccc.Nationality.NONUS_MILITARY; c.country = "TW";
        c.precedence = Tccc.Precedence.PRIORITY; c.patientType = Tccc.PatientType.LITTER; c.status = Tccc.Status.EVAC_REQUESTED;
        c.timeOfInjury = T - 600_000; c.mechanisms.add(Tccc.Mechanism.GSW); c.mechanisms.add(Tccc.Mechanism.FALL); c.mechanismOther = "frag";
        c.injuries.add(new Injury("L thigh", "GSW").at("FRONT", 0.412f, 0.633f));
        Injury burn = new Injury("R forearm", Burns.TYPE); burn.burnPct = 1.5; burn.burnDepth = Tccc.BurnDepth.PARTIAL;
        burn.at("BACK", 0.1f, 0.9f);
        c.injuries.add(burn);
        c.tbsaEstimate = 9.5;
        Vitals v = new Vitals(T - 300_000).pulse(118).bp(92, 60).rr(24).spo2(93).avpu(Tccc.Avpu.VERBAL).pain(7);
        v.source = "garmin";
        c.vitals.add(v);
        c.vitals.add(new Vitals(T - 100_000).pulse(110));
        c.treatments.add(new Treatment(T - 240_000, Tccc.March.M, Treatment.TQ_EXTREMITY, "L leg"));
        c.photos.add(new Photo(T - 200_000, "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08", 284113, 1600, 1200, "L thigh; 1:2"));
        c.notes = "found prone; 1:2"; c.firstResponder = "MEDIC-1";
        return c;
    }

    @Test void everyFieldOfTheSampleIsSet() throws Exception {
        // A field added to these classes fails here until the sample sets it; then the round trip
        // below fails until the summary carries it.
        assertAllSet(full(), new Casualty(), "uid");
        Casualty c = full();
        assertAllSet(c.injuries.get(1), new Injury(), null);
        assertAllSet(c.vitals.get(0), new Vitals(), null);
        assertAllSet(c.treatments.get(0), new Treatment(), null);
    }

    /**
     * The form of an opened card is a copy made through this text, and a draft is kept as it: what
     * the text leaves out, saving the form takes off the card.
     */
    @Test void theTextOfAFormHoldsEveryField() {
        Casualty c = full();
        Casualty back = io.github.vipersq.casualtykit.core.CotCodec.casualtyFromCot(io.github.vipersq.casualtykit.core.CotCodec.toCot(c, T, 0));
        // The editor and the like are on it too, so nothing is set aside for the comparison.
        assertEquals(Summary.of(c).encode(), Summary.of(back).encode());
    }

    @Test void casualtyRoundTrip() throws Exception {
        Casualty c = full();
        Summary s = Summary.decode(Summary.of(c).encode());
        assertNotNull(s);
        assertSame(c, Summary.of(c).casualty);
        assertDeepEquals(c, s.casualty, "casualty");
        assertFalse(s.voided);
        assertFalse(s.conflict);
        assertEquals("", s.handedTo);
    }

    @Test void nullsAndEmptiesRoundTrip() throws Exception {
        Casualty c = new Casualty();
        c.hae = Double.NaN; c.vitals.add(new Vitals(T));
        Treatment t = new Treatment(); t.group = null; c.treatments.add(t);
        assertDeepEquals(c, Summary.decode(Summary.of(c).encode()).casualty, "casualty");
    }

    @Test void cardRoundTripMatchesProjection() throws Exception {
        Card card = CardBridge.fromLegacy(full());
        card.handOver("devA", T + 1000, "TEAM-1", "LZ 2", card.copy());
        card.handOver("devB", T + 2000, "TEAM-2", "", card.copy());
        Summary s = Summary.of(card);
        Summary back = Summary.decode(s.encode());
        assertDeepEquals(CardBridge.project(card), back.casualty, "casualty");
        assertEquals(s.handedTo, back.handedTo);
        assertEquals(s.handedBy, back.handedBy);
        assertEquals(s.conflict, back.conflict);
        assertEquals(2, back.handovers.size());
        assertEquals(Summary.conflicts(card).isEmpty(), !back.conflict);
        assertEquals("TEAM-2", back.handedTo);
        assertEquals("devB", back.handedBy);
        assertEquals(Arrays.asList("TEAM-2", "TEAM-1"), Summary.recent(Arrays.asList(back), "to", 5, null));
        assertEquals(Arrays.asList("LZ 2"), Summary.recent(Arrays.asList(back), "at", 5, null));
    }

    @Test void theSummaryWrittenIsTheOneReadFromTheStoredEvent() throws Exception {
        Casualty c = full();
        c.lat = 25.0339641234567; c.lon = -121.5644689876543; c.hae = 62.456789; c.notes = "";
        // An earlier version's casualty, stored as the event made from it.
        String legacy = io.github.vipersq.casualtykit.core.CotCodec.toCot(c, T, 86_400_000L);
        assertEquals(Summary.fromEvent(CardStorage.Kind.LEGACY, legacy).encode(),
                Summary.of(io.github.vipersq.casualtykit.core.CotCodec.casualtyFromCot(legacy)).encode());
        // A card that merges, stored as its event.
        Card card = CardBridge.fromLegacy(c);
        card.handOver("devA", T + 1000, "TEAM-1", "LZ", card.copy());
        String event = io.github.vipersq.casualtykit.core.crdt.CardCot.toCot(card, T, 86_400_000L);
        assertEquals(Summary.of(card).encode(), Summary.fromEvent(CardStorage.Kind.CRDT, event).encode());
        // A withdrawn card.
        card.voidCard("devA", T + 2000, "withdrawn");
        event = io.github.vipersq.casualtykit.core.crdt.CardCot.toCot(card, T, 86_400_000L);
        assertEquals(Summary.of(card).encode(), Summary.fromEvent(CardStorage.Kind.CRDT, event).encode());
    }

    @Test void aDefaultNationalityIsNotStored() {
        Card bare = new Card("CASKIT-N1");
        bare.assess("devA", T, Card.WHAT_PRECEDENCE, Tccc.Precedence.URGENT.name());
        String enc = Summary.of(bare).encode();
        assertFalse(enc.contains(CardBridge.project(bare).nationality.name()), enc);
    }

    @Test void withdrawnCard() {
        Card card = CardBridge.fromLegacy(full());
        card.voidCard("devA", T + 5000, "withdrawn");
        Summary back = Summary.decode(Summary.of(card).encode());
        assertTrue(back.voided);
        assertNull(back.casualty);
    }

    @Test void missingNationalityTakesTheDefaultWhenRead() {
        Casualty c = full();
        Card card = CardBridge.fromLegacy(c);
        Card bare = new Card(card.uid);
        bare.assess("devA", T, Card.WHAT_PRECEDENCE, Tccc.Precedence.URGENT.name());
        String enc = Summary.of(bare).encode();
        assertTrue(Summary.decode(enc).nationalityMissing);
        Tccc.Nationality first = Summary.decode(enc).casualty.nationality;
        assertEquals(CardBridge.project(bare).nationality, first);
    }

    @Test void otherVersionsAndDamageAreNotRead() {
        String enc = Summary.of(full()).encode();
        assertNull(Summary.decode(enc.replaceFirst("S" + Summary.VERSION, "S" + (Summary.VERSION + 1))));
        assertNull(Summary.decode(enc.substring(0, enc.length() - 3)));
        assertNull(Summary.decode(enc + "1:x"));
        assertNull(Summary.decode(null));
    }

    // ------------------------------------------------------------------ helpers

    static void assertAllSet(Object sample, Object fresh, String except) throws Exception {
        for (Field f : sample.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getName().equals(except)) continue;
            f.setAccessible(true);
            Object a = f.get(sample), b = f.get(fresh);
            boolean same = a == null ? b == null : a instanceof Collection ? ((Collection<?>) a).isEmpty() : a.equals(b);
            assertFalse(same, sample.getClass().getSimpleName() + "." + f.getName() + " is not set in the sample");
        }
    }

    static void assertDeepEquals(Object a, Object b, String path) throws Exception {
        if (a == null || b == null) { assertEquals(a, b, path); return; }
        if (a instanceof Collection) {
            assertEquals(((Collection<?>) a).size(), ((Collection<?>) b).size(), path + " size");
            Iterator<?> i = ((Collection<?>) a).iterator(), j = ((Collection<?>) b).iterator();
            int k = 0;
            while (i.hasNext()) assertDeepEquals(i.next(), j.next(), path + "[" + k++ + "]");
            return;
        }
        Class<?> t = a.getClass();
        if (t.isPrimitive() || a instanceof Number || a instanceof String || a instanceof Boolean || t.isEnum() || a instanceof Character) {
            if (a instanceof Double && ((Double) a).isNaN()) { assertTrue(((Double) b).isNaN(), path); return; }
            assertEquals(a, b, path);
            return;
        }
        assertEquals(t, b.getClass(), path + " class");
        for (Field f : t.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            assertDeepEquals(f.get(a), f.get(b), path + "." + f.getName());
        }
    }

}
