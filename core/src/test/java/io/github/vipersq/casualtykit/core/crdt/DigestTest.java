package io.github.vipersq.casualtykit.core.crdt;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import io.github.vipersq.casualtykit.core.store.Summary;

class DigestTest {
    static Card card(String uid, String name) {
        Card c = new Card(uid);
        c.set("dev-a", 1000, "name", name);
        return c;
    }

    static Map<String, Integer> states(Card... cards) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Card c : cards) m.put(c.uid, Digest.state(c));
        return m;
    }

    @Test void theCatchUpSettingGivesTheTimeBetweenDigests() {
        assertEquals(5 * 60_000L, Digest.everyMs("5"));
        assertEquals(15 * 60_000L, Digest.everyMs("15"));
        assertEquals(60 * 60_000L, Digest.everyMs("60"));
        assertEquals(0, Digest.everyMs("off"));
        assertEquals(15 * 60_000L, Digest.everyMs(null));
        assertEquals(15 * 60_000L, Digest.everyMs("7"));
    }

    @Test void theBucketCountGrowsWithTheCardsAndStaysBounded() {
        assertEquals(16, Digest.bucketsFor(0));
        assertEquals(16, Digest.bucketsFor(128));
        assertEquals(32, Digest.bucketsFor(129));
        assertEquals(1024, Digest.bucketsFor(10_000));
        assertEquals(1024, Digest.bucketsFor(1_000_000));
        // At most 4 KB of hashes in the event.
        assertEquals(4096, Digest.of(new HashMap<String, Integer>(), 1024).hex().length());
    }

    @Test void theSameCardsGiveTheSameDigestInAnyOrder() {
        Card a = card("CASKIT-a", "A"), b = card("CASKIT-b", "B"), c = card("CASKIT-c", "C");
        Map<String, Integer> one = states(a, b, c), two = new TreeMap<>(Collections.reverseOrder());
        two.putAll(one);
        assertEquals(Digest.of(one, 16).hex(), Digest.of(two, 16).hex());
        assertTrue(Digest.of(one, 64).differing(Digest.of(two, 64)).isEmpty());
    }

    @Test void oneMoreEntryChangesOnlyItsBucket() {
        Card a = card("CASKIT-a", "A"), b = card("CASKIT-b", "B");
        Card a2 = Card.merge(a, new Card("CASKIT-a"));
        a2.set("dev-b", 2000, "unit", "2nd PLT");
        Digest mine = Digest.of(states(a, b), 64), theirs = Digest.of(states(a2, b), 64);
        assertEquals(Arrays.asList(Digest.bucket("CASKIT-a", 64)), mine.differing(theirs));
    }

    @Test void aMissingCardChangesItsBucket() {
        Card a = card("CASKIT-a", "A"), b = card("CASKIT-b", "B");
        List<Integer> d = Digest.of(states(a), 32).differing(Digest.of(states(a, b), 32));
        assertEquals(Arrays.asList(Digest.bucket("CASKIT-b", 32)), d);
    }

    @Test void equalCardsHaveEqualStates() {
        Card a = card("CASKIT-a", "A");
        Card b = Card.merge(new Card("CASKIT-a"), a);
        assertEquals(a, b);
        assertEquals(Digest.state(a), Digest.state(b));
        b.set("dev-b", 2000, "name", "B");
        assertNotEquals(Digest.state(a), Digest.state(b));
    }

    @Test void aDigestGoesThroughItsEvent() {
        Digest d = Digest.of(states(card("CASKIT-a", "A"), card("CASKIT-b", "B")), 32);
        String xml = d.toCot("ANDROID-1234 abc", 1_000_000L, 60_000L);
        assertTrue(xml.contains("type=\"" + Digest.TYPE + "\""));
        assertTrue(xml.contains("uid=\"CASKIT-DIGEST-ANDROID-1234_abc\""));
        Digest back = Digest.fromCot(xml);
        assertNotNull(back);
        assertEquals(32, back.n);
        assertEquals(d.hex(), back.hex());
        assertNull(Digest.fromCot(xml.replace(Digest.TYPE, "a-f-G")));
        assertNull(Digest.fromHex(32, d.hex().substring(4)));
        assertNull(Digest.fromHex(24, d.hex()));
    }

    @Test void theSummaryKeepsTheStateOfAMergingCard() {
        Card a = card("CASKIT-a", "A");
        Summary s = Summary.decode(Summary.of(a).encode());
        assertTrue(s.merges);
        assertEquals(Digest.state(a), s.state);
        a.voidCard("dev-a", 3000, "test");
        Summary v = Summary.decode(Summary.of(a).encode());
        assertTrue(v.voided && v.merges);
        assertEquals(Digest.state(a), v.state);
    }
}
