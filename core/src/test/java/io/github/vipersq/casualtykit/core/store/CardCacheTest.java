package io.github.vipersq.casualtykit.core.store;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.vipersq.casualtykit.core.crdt.Card;

/** Only the cards used last are held; any other is decoded again, and an unreadable one is never taken for none. */
class CardCacheTest {
    final Map<String, Card> stored = new HashMap<>();
    int loads;

    CardCache cache(int cap) {
        CardCache c = new CardCache(cap);
        c.setLoader(uid -> { loads++; return stored.get(uid); });
        return c;
    }

    @Test void holdsTheLastUsedAndDecodesTheRest() {
        CardCache c = cache(2);
        for (String u : new String[] { "A", "B", "C" }) { Card k = new Card(u); stored.put(u, k); c.put(u, k); }
        assertEquals(0, loads);
        assertSame(stored.get("C"), c.get("C"));
        assertSame(stored.get("A"), c.get("A"));
        assertEquals(1, loads, "A was evicted and decoded again");
        assertTrue(c.keySet().containsAll(java.util.Arrays.asList("A", "B", "C")));
        assertTrue(c.containsKey("B"));
    }

    @Test void unknownIsNullAndUnreadableThrows() {
        CardCache c = cache(4);
        assertNull(c.get("X"));
        c.known("Y");
        assertThrows(IllegalStateException.class, () -> c.get("Y"));
        CardCache broken = new CardCache(4);
        broken.setLoader(uid -> { throw new Exception("disk"); });
        broken.known("Z");
        assertThrows(IllegalStateException.class, () -> broken.get("Z"));
    }

    @Test void removeAndClear() {
        CardCache c = cache(4);
        c.put("A", new Card("A"));
        c.remove("A");
        assertNull(c.get("A"));
        c.put("B", new Card("B"));
        c.clear();
        assertFalse(c.containsKey("B"));
    }

    @Test void withoutALoaderEveryCardIsHeld() {
        CardCache c = new CardCache(1);
        c.put("A", new Card("A"));
        c.put("B", new Card("B"));
        assertNotNull(c.get("A"));
        assertEquals(2, c.held().size());
    }
}
