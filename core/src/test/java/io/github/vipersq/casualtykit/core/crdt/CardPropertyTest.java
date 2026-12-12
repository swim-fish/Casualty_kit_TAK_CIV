package io.github.vipersq.casualtykit.core.crdt;

import static io.github.vipersq.casualtykit.core.crdt.Card.attrs;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import io.github.vipersq.casualtykit.core.Tccc;

/**
 * Random runs: several devices edit one card and exchange it in any order. The merge has to be
 * commutative, associative and idempotent, never lose what either side holds, and bring every
 * device to the same card. A failure prints the seed that reproduces it.
 */
class CardPropertyTest {
    static final String[] DEVICES = { "devA", "devB", "devC", "devD" };
    static final String[] FIELDS = { "name", "blood", "allergies", "unit" };
    static final String[] LOCS = { "R forearm", "L hand", "chest" };
    static final long T = 1765332900000L;

    /** One random edit by the device that owns the replica. Clocks are deliberately unreliable. */
    static void edit(Card c, String dev, Random r) {
        long t = T + r.nextInt(600) * 1000L;
        switch (r.nextInt(12)) {
            case 0: case 1: c.add(dev, t, Entry.VITALS, attrs("hr", String.valueOf(60 + r.nextInt(90)))); break;
            case 2: c.add(dev, t, Entry.TX, attrs("group", "M", "code", "TQ-EXTREMITY", "detail", LOCS[r.nextInt(3)])); break;
            case 3:
                if (r.nextBoolean()) c.add(dev, t, Entry.NOTE, attrs("v", "note " + r.nextInt(1000)));
                else c.observeField(FIELDS[r.nextInt(FIELDS.length)], T + r.nextInt(600) * 1000L, "seen" + r.nextInt(3));
                break;
            case 4: case 5: c.set(dev, t, FIELDS[r.nextInt(FIELDS.length)], "v" + r.nextInt(5)); break;
            case 6: c.assess(dev, t, Card.WHAT_STATUS, Tccc.Status.values()[r.nextInt(Tccc.Status.values().length)].name()); break;
            case 7: c.assess(dev, t, Card.WHAT_PRECEDENCE, Tccc.Precedence.values()[r.nextInt(5)].name()); break;
            case 8: c.burn(dev, t, LOCS[r.nextInt(3)], String.valueOf(r.nextInt(9)), r.nextBoolean() ? "PARTIAL" : null); break;
            case 9: {
                List<Entry> all = new ArrayList<>(c.entries.values());
                if (!all.isEmpty()) c.voidEntry(dev, t, all.get(r.nextInt(all.size())).id(), "entry-error");
                else c.voidCard(dev, t, "duplicate");
                break;
            }
            case 10:
                if (r.nextBoolean()) c.setPosition(dev, t, 25 + r.nextInt(100) / 1000.0, 121 + r.nextInt(100) / 1000.0);
                else CardBridge.observeMove(c, 25 + r.nextInt(3) / 1000.0, 121.5);
                break;
            default: {
                if (c.assessAuto(dev, t, Tccc.Status.EVAC_REQUESTED) == null) {
                    List<Entry> heads = c.heads(Card.WHAT_STATUS);
                    if (!heads.isEmpty()) c.revertAuto(dev, t, heads.get(r.nextInt(heads.size())).id());
                }
            }
        }
    }

    /** Replicas after a random mix of edits and one-way deliveries, left in different states. */
    static Card[] run(Random r, int steps) {
        Card[] reps = new Card[DEVICES.length];
        for (int i = 0; i < reps.length; i++) reps[i] = new Card("TWEMS-P");
        for (int s = 0; s < steps; s++) {
            int i = r.nextInt(reps.length);
            if (r.nextInt(4) == 0) reps[i] = Card.merge(reps[i], reps[r.nextInt(reps.length)]);
            else edit(reps[i], DEVICES[i], r);
        }
        return reps;
    }

    static boolean covers(Card whole, Card part) {
        for (String d : part.vv.keySet()) if (whole.vv.get(d) == null || whole.vv.get(d) < part.vv.get(d)) return false;
        return whole.entries.keySet().containsAll(part.entries.keySet());
    }

    @Test void mergeLaws() {
        long base = System.nanoTime();
        for (int run = 0; run < 300; run++) {
            long seed = base + run;
            Random r = new Random(seed);
            Card[] reps = run(r, 10 + r.nextInt(70));
            String at = "seed " + seed;
            Card a = reps[r.nextInt(4)], b = reps[r.nextInt(4)], c = reps[r.nextInt(4)];
            Card ab = Card.merge(a, b);
            assertEquals(ab, Card.merge(b, a), at);
            assertEquals(Card.merge(ab, c), Card.merge(a, Card.merge(b, c)), at);
            assertEquals(a, Card.merge(a, a), at);
            assertEquals(ab, Card.merge(ab, a), at);
            assertEquals(ab, Card.merge(ab, b), at);
            assertTrue(covers(ab, a) && covers(ab, b), at);
            assertEquals(ab, CardCodec.decode(CardCodec.encode(ab)), at);
        }
    }

    @Test void devicesConvergeWhateverTheOrderAndRepetitionOfDelivery() {
        long base = System.nanoTime();
        for (int run = 0; run < 200; run++) {
            long seed = base + run;
            Random r = new Random(seed);
            Card[] reps = run(r, 20 + r.nextInt(80));
            String at = "seed " + seed;
            // The states now in flight: each device's card, as an encoded event that may arrive at
            // any device, in any order, more than once.
            List<String> inFlight = new ArrayList<>();
            for (Card c : reps) inFlight.add(CardCodec.encode(c));
            for (int i = 0; i < reps.length; i++) {
                List<String> deliveries = new ArrayList<>(inFlight);
                for (int k = 0; k < 6; k++) deliveries.add(inFlight.get(r.nextInt(inFlight.size())));
                java.util.Collections.shuffle(deliveries, r);
                for (String xml : deliveries) reps[i] = Card.merge(reps[i], CardCodec.decode(xml));
            }
            for (int i = 1; i < reps.length; i++) {
                assertEquals(reps[0], reps[i], at);
                assertEquals(reps[0].status(), reps[i].status(), at);
                assertEquals(reps[0].position(), reps[i].position(), at);
            }
        }
    }

    @Test void aValueSeenAndReplacedDoesNotComeBack() {
        long base = System.nanoTime();
        for (int run = 0; run < 200; run++) {
            long seed = base + run;
            Random r = new Random(seed);
            Card[] reps = run(r, 30);
            Card all = reps[0];
            for (Card c : reps) all = Card.merge(all, c);
            Card writer = all.copy();
            writer.set("devA", T, "blood", "settled");
            // Old states delivered afterwards must not bring the replaced values back.
            for (Card c : reps) writer = Card.merge(writer, c);
            assertEquals(1, writer.fieldValues("blood").size(), "seed " + seed);
            assertEquals("settled", writer.field("blood"), "seed " + seed);
        }
    }
}
