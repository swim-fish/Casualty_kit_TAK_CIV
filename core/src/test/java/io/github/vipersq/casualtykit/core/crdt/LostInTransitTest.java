package io.github.vipersq.casualtykit.core.crdt;

import static io.github.vipersq.casualtykit.core.crdt.Card.attrs;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import io.github.vipersq.casualtykit.core.CotCodec;

/**
 * WinTAK sends a marker on without the elements that have a character outside the BMP, such as an
 * emoji or a rare Han character, in an attribute. The rest of the card arrives, version vector
 * included. A field that got lost that way must not be taken for one that was replaced.
 */
class LostInTransitTest {
    static final String A = "devA", B = "devB", C = "devC";
    static final long T = 1765332900000L;
    /** U+20BB7, a Han character outside the BMP, and an ambulance. */
    static final String RARE = "\uD842\uDFB7\u91CE", EMOJI = "Team \uD83D\uDE91";

    static Card card() {
        Card c = new Card("CASKIT-TEST-LOST");
        c.set(A, T, "blood", "O+");
        c.set(A, T, "name", RARE);
        c.set(A, T, "unit", EMOJI);
        c.setPosition(A, T, 25.033964, 121.564468);
        return c;
    }

    /** The event after WinTAK sent it on. */
    static Card relayed(Card c) { return CardCodec.decode(drop(CardCodec.encode(c))); }
    /** As {@link #relayed}, of a card written by 0.8.0, which adds nothing that names what may get lost. */
    static Card relayedFromOld(Card c) { return CardCodec.decode(drop(old(CardCodec.encode(c)))); }

    static String drop(String xml) {
        try {
            Element root = CotCodec.parseXml(xml);
            prune(root);
            return CotCodec.writeXml(root.getOwnerDocument());
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    private static void prune(Element e) {
        List<Element> out = new ArrayList<>();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element)) continue;
            NamedNodeMap as = n.getAttributes();
            boolean bad = false;
            for (int i = 0; i < as.getLength(); i++) for (char ch : as.item(i).getNodeValue().toCharArray()) bad |= Character.isSurrogate(ch);
            if (bad) out.add((Element) n); else prune((Element) n);
        }
        for (Element x : out) e.removeChild(x);
    }
    static String old(String xml) {
        try {
            Element root = CotCodec.parseXml(xml);
            root.removeAttribute(CardCodec.HELD); root.removeAttribute(CardCodec.SAW);
            return CotCodec.writeXml(root.getOwnerDocument());
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    @Test void theDeviceThatMadeTheCardKeepsItsFields() {
        Card mine = card(), in = relayed(mine);
        assertEquals("", in.field("name"), "the copy did lose the name");
        assertEquals(mine, Card.merge(mine, in));
        assertEquals(mine, Card.merge(in, mine));
        assertNotEquals(mine, in, "so the whole card is sent again");
    }

    @Test void aCardFromAnOlderVersionKeepsItsFieldsToo() {
        Card mine = card(), in = relayedFromOld(mine);
        assertEquals(mine, Card.merge(mine, in));
        assertEquals(mine, Card.merge(in, mine));
    }

    @Test void aDeviceThatOnlyGotTheDamagedCopyDoesNotDeleteTheFieldsElsewhere() {
        Card mine = card(), b = relayed(mine);
        b.set(B, T + 1000, "blood", "A+");
        // Stored and sent on by B: what was lost stays known as lost.
        b = CardCodec.decode(CardCodec.encode(b));
        Card m = Card.merge(mine, b);
        assertEquals(RARE, m.field("name"));
        assertEquals(EMOJI, m.field("unit"));
        assertEquals("A+", m.field("blood"));
        assertEquals(m, Card.merge(b, mine));
        assertEquals(m, Card.merge(b, m), "and B is made whole by the next copy");
    }

    @Test void aNewValueThatGotLostDoesNotBringTheOldOneBackOrDisappear() {
        Card a = card();
        a.set(A, T, "name", "LIN");
        Card b = a.copy();
        a.set(A, T + 1000, "name", RARE);
        b = Card.merge(b, relayed(a));
        assertEquals("", b.field("name"), "LIN was replaced");
        assertEquals(RARE, Card.merge(b, a).field("name"));
        assertFalse(Card.merge(b, a).conflictingFields().contains("name"));
    }

    @Test void oneSideOfAConflictThatGotLostStaysInConflict() {
        Card a = card(), b = a.copy();
        a.set(A, T + 1000, "name", "LIN"); b.set(B, T + 2000, "name", RARE + "2");
        Card both = Card.merge(a, b);
        assertEquals(2, both.fieldValues("name").size());
        assertEquals(both, Card.merge(both, relayed(both)));
    }

    @Test void aFieldReplacedByAPersonIsStillReplaced() {
        Card a = card(), b = a.copy();
        b.set(B, T + 1000, "name", "LIN");
        assertEquals("LIN", Card.merge(a, relayed(b)).field("name"));
        assertFalse(Card.merge(a, relayed(b)).conflictingFields().contains("name"));
        b.set(B, T + 2000, "unit", "");
        assertEquals("", Card.merge(a, relayed(b)).field("unit"), "emptied on purpose");
    }

    @Test void writingAFieldWhoseValueGotLostAsksBothToBeSettled() {
        Card a = card(), b = relayed(a);
        b.set(B, T + 1000, "name", "LIN");
        Card m = Card.merge(a, b);
        assertEquals(2, m.fieldValues("name").size(), "B never saw the name it wrote over");
        m.set(A, T + 2000, "name", RARE);
        assertEquals(1, Card.merge(b, m).fieldValues("name").size());
    }

    @Test void aLostCallsignDoesNotReuseEditNumbers() {
        Card a = card();
        a.callsign(A, "MEDIC \uD83D\uDE91");
        Card back = relayed(a);
        assertEquals(a.versionVector(), back.versionVector());
        assertEquals(a, Card.merge(a, back));
    }

    @Test void recordsThatGotLostComeBackWithTheNextCopy() {
        Card a = card();
        a.add(A, T, Entry.TX, attrs("group", "M", "code", "OTHER", "detail", EMOJI));
        assertEquals(a, Card.merge(relayed(a), a));
    }

    @Test void aCardWithoutSuchCharactersIsWrittenAsBefore() {
        Card c = new Card("CASKIT-TEST-PLAIN");
        c.set(A, T, "name", "\u6797"); c.callsign(A, "MEDIC-1");
        String xml = CardCodec.encode(c);
        assertEquals(old(xml), xml);
        assertFalse(xml.contains(CardCodec.HELD + "="));
    }

    @Test void anOlderVersionReadsTheSameCard() {
        Card c = card();
        assertEquals(c, CardCodec.decode(old(CardCodec.encode(c))));
    }

    @Test void nonsenseInTheListIsIgnored() {
        Card c = card();
        String xml = old(CardCodec.encode(c)).replace(" v=\"2\"", " v=\"2\" held=\"x name= =devA:1 name=devA:0 blood=devA:1\" saw=\": devA: devA:x\"");
        assertEquals(c, CardCodec.decode(xml));
    }

    /**
     * The vectors other programs test with. To make them again after an intended change, set
     * CASUALTYKIT_WRITE_EXAMPLES as for the examples, then update vectors.json.
     */
    @Test void theVectorsHoldWhatThisCodeWrites() throws Exception {
        Card a = new Card("CASKIT-EXAMPLE-0104");
        a.setPosition("a1b2c3d4e5", T, 25.03, 121.56);
        a.set("a1b2c3d4e5", T, "name", RARE);
        a.set("a1b2c3d4e5", T, "unit", EMOJI);
        a.set("a1b2c3d4e5", T, "blood", "O+");
        a.callsign("a1b2c3d4e5", "MEDIC-1 \uD83D\uDE91");
        String xmlA = CardCot.toCot(a, T, 86400000L);
        Card b = CardCot.fromCot(drop(xmlA));
        b.set("0f9e8d7c6b", T + 60000, "blood", "A+");
        b.callsign("0f9e8d7c6b", "MEDIC-2");
        String xmlB = CardCot.toCot(b, T + 60000, 86400000L);
        String xmlR = CardCot.toCot(Card.merge(a, b), T + 60000, 86400000L);
        String[] name = { "lost-a.cot", "lost-b.cot", "lost-result.cot" }, xml = { xmlA, xmlB, xmlR };
        for (int i = 0; i < 3; i++) {
            java.nio.file.Path p = java.nio.file.Paths.get("../docs/cot-schema/vectors", name[i]);
            if ("1".equals(System.getenv("CASUALTYKIT_WRITE_EXAMPLES"))) java.nio.file.Files.write(p, xml[i].getBytes("UTF-8"));
            assertEquals(CardCot.fromCot(xml[i]), CardCot.fromCot(new String(java.nio.file.Files.readAllBytes(p), "UTF-8")), name[i]);
        }
        assertEquals(RARE, CardCot.fromCot(xmlR).field("name"));
        assertEquals(EMOJI, CardCot.fromCot(xmlR).field("unit"));
        assertEquals("A+", CardCot.fromCot(xmlR).field("blood"));
    }

    /** Several devices, copies damaged at random: nothing is lost, and all end with the same card. */
    @Test void devicesConvergeWhenDamagedCopiesGoAround() {
        long base = System.nanoTime();
        String[] dev = { A, B, C };
        for (int run = 0; run < 300; run++) {
            long seed = base + run;
            Random r = new Random(seed);
            // whole: what the devices would hold if no copy had been damaged.
            Card[] is = { card(), card(), card() }, whole = { card(), card(), card() };
            for (int s = 0; s < 40; s++) {
                int i = r.nextInt(3), j = r.nextInt(3);
                if (r.nextBoolean()) {
                    String f = r.nextBoolean() ? "name" : "unit", v = (r.nextBoolean() ? RARE : "LIN") + r.nextInt(9);
                    is[i].set(dev[i], T + s, f, v);
                    whole[i].set(dev[i], T + s, f, v);
                } else {
                    is[i] = Card.merge(is[i], r.nextBoolean() ? relayed(is[j]) : CardCodec.decode(CardCodec.encode(is[j])));
                    whole[i] = Card.merge(whole[i], whole[j]);
                }
            }
            Card a = is[0], b = is[1], c = is[2];
            Card m = Card.merge(Card.merge(a, b), c);
            assertEquals(m, Card.merge(a, Card.merge(b, c)), "seed " + seed);
            assertEquals(m, Card.merge(c, Card.merge(b, a)), "seed " + seed);
            assertEquals(m, Card.merge(m, relayed(m)), "seed " + seed);
            assertTrue(m.lost.isEmpty(), "seed " + seed);
            Card w = Card.merge(Card.merge(whole[0], whole[1]), whole[2]);
            for (String f : new String[] { "name", "unit" }) for (String v : w.fieldValues(f))
                assertTrue(m.fieldValues(f).contains(v), "seed " + seed + " lost " + f);
        }
    }
}
