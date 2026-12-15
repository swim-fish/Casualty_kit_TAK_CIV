package io.github.vipersq.casualtykit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Collections;

import org.junit.jupiter.api.Test;

class SendLogTest {
    static final long MIN = 60_000L;
    static final long T0 = 1_800_000_000_000L;

    @Test
    void nothingIsSentAgainWithoutAnOutage() {
        SendLog log = new SendLog();
        log.sent("C1", T0);
        assertEquals(Collections.emptyList(), log.up(T0 + MIN));
    }

    @Test
    void cardsSentDuringTheOutageAreSentAgain() {
        SendLog log = new SendLog();
        log.down(T0);
        log.sent("C2", T0 + 2 * MIN);
        log.sent("C1", T0 + 3 * MIN);
        assertEquals(Arrays.asList("C1", "C2"), log.up(T0 + 5 * MIN));
        assertFalse(log.isDown());
        assertEquals(Collections.emptyList(), log.up(T0 + 6 * MIN), "the outage is forgotten once handled");
    }

    @Test
    void cardsSentShortlyBeforeTheLinkWasSeenDownAreSentAgain() {
        // The link looked connected for 9 minutes after it died (communication test 1, S3).
        SendLog log = new SendLog();
        log.sent("HALF_OPEN", T0 - 9 * MIN);
        log.sent("OLD", T0 - 11 * MIN);
        log.down(T0);
        assertEquals(Collections.singletonList("HALF_OPEN"), log.up(T0 + MIN));
    }

    @Test
    void theFirstDownCounts() {
        SendLog log = new SendLog();
        log.down(T0);
        log.down(T0 + 30 * MIN);
        log.sent("C1", T0 + MIN);
        assertEquals(Collections.singletonList("C1"), log.up(T0 + 40 * MIN));
    }

    @Test
    void theLatestSendIsKept() {
        SendLog log = new SendLog();
        log.sent("C1", T0 + 20 * MIN);
        log.sent("C1", T0);
        log.down(T0 + 25 * MIN);
        assertEquals(Collections.singletonList("C1"), log.up(T0 + 26 * MIN));
    }

    @Test
    void oldEntriesArePrunedWhenTheLinkIsBack() {
        SendLog log = new SendLog();
        log.sent("OLD", T0);
        log.sent("NEW", T0 + 59 * MIN);
        log.down(T0 + 59 * MIN);
        log.up(T0 + 60 * MIN);
        assertEquals(1, log.size());
    }

    @Test
    void forgottenCardsAreNotSentAgain() {
        SendLog log = new SendLog();
        log.down(T0);
        log.sent("C1", T0 + MIN);
        log.forget("C1");
        assertEquals(Collections.emptyList(), log.up(T0 + 2 * MIN));
    }

    @Test
    void anOutageSurvivesARestart() {
        SendLog log = new SendLog();
        log.down(T0);
        log.sent("CASKIT-a b", T0 + MIN);
        log.sent("C2", T0 + 2 * MIN);
        SendLog back = SendLog.read(log.write());
        assertTrue(back.isDown());
        assertEquals(Arrays.asList("C2", "CASKIT-a b"), back.up(T0 + 3 * MIN));
    }

    @Test
    void unreadableLinesAreSkipped() {
        SendLog log = SendLog.read("# x\njunk\ndown nope\n12 \nabc C1\n" + T0 + " C2\n");
        assertFalse(log.isDown());
        assertEquals(1, log.size());
        assertEquals(0, SendLog.read(null).size());
    }
}
