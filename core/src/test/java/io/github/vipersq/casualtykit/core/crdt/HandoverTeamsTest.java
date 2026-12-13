package io.github.vipersq.casualtykit.core.crdt;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The teams offered in the handover dialog, and the receiving device kept on a handover. */
class HandoverTeamsTest {
    static final String A = "devA", B = "devB";
    static final long T = 1765332900000L;

    @Test void parseTakesLinesAndCommasWithoutBlanksOrRepeats() {
        assertEquals(Arrays.asList("MEDEVAC-1", "LZ BLUE", "Role 2"),
                HandoverTeams.parse(" MEDEVAC-1 \r\n\nLZ BLUE,medevac-1，Role 2\n"));
        assertTrue(HandoverTeams.parse(null).isEmpty());
        assertTrue(HandoverTeams.parse(" \n , ").isEmpty());
        assertEquals("MEDEVAC-1\nlz blue", HandoverTeams.join(Arrays.asList("MEDEVAC-1", " lz blue", "LZ BLUE")));
        assertTrue(HandoverTeams.same(" MEDEVAC-1", "medevac-1 "));
    }

    @Test void recentIsLatestFirstAndLeavesOutListedAndWithdrawn() {
        Card one = CardTest.shared();
        one.handOver(A, T + 1000, "MEDEVAC-1", null, one.copy());
        one.handOver(A, T + 5000, "Role 2", null, one.copy());
        Card two = new Card("TWEMS-2");
        two.handOver(B, T + 3000, "medevac-1", "LZ", two.copy());
        two.handOver(B, T + 4000, "CASEVAC-3", null, two.copy());
        Card gone = new Card("TWEMS-3");
        gone.handOver(A, T + 9000, "HIDDEN", null, gone.copy());
        gone.voidCard(A, T + 9500, "duplicate");

        List<Card> cards = Arrays.asList(one, two, gone);
        assertEquals(Arrays.asList("Role 2", "CASEVAC-3", "medevac-1"), HandoverTeams.recent(cards, 10, null));
        assertEquals(Arrays.asList("Role 2", "medevac-1"), HandoverTeams.recent(cards, 10, Collections.singletonList("CASEVAC-3")));
        assertEquals(Collections.singletonList("Role 2"), HandoverTeams.recent(cards, 1, null));
        assertEquals(Collections.singletonList("LZ"), HandoverTeams.recent(cards, "at", 10, null), "places: only handovers that name one");
    }

    @Test void receivingDeviceIsKeptAndTravels() {
        Card a = CardTest.shared();
        Entry e = a.handOver(A, T + 1000, "MEDEVAC-1", "LZ BLUE", "ANDROID-0123", a.copy());
        assertEquals("ANDROID-0123", e.get(Entry.TO_UID));
        Card b = CardCodec.decode(CardCodec.encode(a));
        assertEquals(a, b);
        assertEquals("ANDROID-0123", Card.latest(b.handovers()).get(Entry.TO_UID));
    }

    @Test void typedTeamWritesTheSameCardAsBefore() {
        Card a = CardTest.shared(), b = CardTest.shared();
        a.handOver(A, T + 1000, "MEDEVAC-1", "LZ BLUE", a.copy());
        b.handOver(A, T + 1000, "MEDEVAC-1", "LZ BLUE", null, b.copy());
        assertEquals(CardCodec.encode(a), CardCodec.encode(b));
        assertFalse(CardCodec.encode(a).contains(Entry.TO_UID));
    }
}
