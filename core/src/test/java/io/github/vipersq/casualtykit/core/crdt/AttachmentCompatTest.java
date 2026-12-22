package io.github.vipersq.casualtykit.core.crdt;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import io.github.vipersq.casualtykit.core.Casualty;

/**
 * Step 0, AT1 of {@code docs/plans/photo-attachments.md}: a card that carries an {@code att} record,
 * as 0.8 will write it, read by the 0.7.x code that does not know that kind. The 0.7.x readers must
 * keep it, merge it, count it in the digest and send it on, or 0.8 needs a schema bump.
 */
class AttachmentCompatTest {
    static final String A = CardTest.A, B = CardTest.B;
    static final long T = CardTest.T;
    static final String SHA = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08";
    /** The record as 0.8 writes it, from a device the 0.7.x reader has never heard of. */
    static final String ATT = "<att d='devP:1' t='" + (T + 90_000) + "' sha='" + SHA + "' size='284113'"
            + " mime='image/jpeg' kind='photo' w='1600' h='1200' cap='Left thigh, after TQ'/>";

    /** The shared card with an {@code att} record inserted as 0.8 would send it. */
    static Card withAttachment() {
        String xml = CardCodec.encode(CardTest.shared());
        String withAtt = xml.replace("</" + CardCodec.DETAIL + ">", ATT + "</" + CardCodec.DETAIL + ">");
        assertNotEquals(xml, withAtt, "the record was inserted");
        Card c = CardCodec.decode(withAtt);
        assertNotNull(c);
        return c;
    }

    @Test void anUnknownRecordKindIsKeptAndWrittenBack() {
        Card c = withAttachment();
        assertEquals(1, c.live("att").size());
        Entry e = c.live("att").get(0);
        assertEquals("devP:1", e.id());
        assertEquals(SHA, e.get("sha"));
        assertEquals("Left thigh, after TQ", e.get("cap"));
        String out = CardCodec.encode(c);
        assertTrue(out.contains("<att "), out);
        assertEquals(c, CardCodec.decode(out), "round trip");
        assertEquals(out, CardCodec.encode(CardCodec.decode(out)), "stable encoding");
    }

    @Test void mergeWithACardWithoutItKeepsItBothWays() {
        Card att = withAttachment(), plain = CardTest.shared();
        Card[] both = CardTest.exchange(att, plain);
        assertEquals(both[0], both[1]);
        assertEquals(1, both[0].live("att").size());
        // The card that has it has seen the author's edit, so the one without it is behind, not ahead.
        assertEquals(att, Card.merge(att, plain));
    }

    @Test void theDigestCountsItSoCatchUpRepairsAMissingRecord() {
        Card att = withAttachment(), plain = CardTest.shared();
        assertNotEquals(Digest.state(att), Digest.state(plain));
        assertEquals(Digest.state(att), Digest.state(Card.merge(plain, att)));
    }

    @Test void aLocalEditOnA07DeviceKeepsIt() {
        Card card = withAttachment();
        Card seen = card.copy();
        Casualty after = CardBridge.project(card);
        after.notes = "edited on a 0.7 device";
        CardBridge.applyEdit(card, seen, after, B, "MEDIC-B", T + 120_000);
        assertEquals("edited on a 0.7 device", CardBridge.project(card).notes);
        assertEquals(1, card.live("att").size(), "the edit leaves the record alone");
        assertTrue(CardCodec.encode(card).contains("sha='" + SHA + "'") || CardCodec.encode(card).contains("sha=\"" + SHA + "\""));
    }

    @Test void theRecordIsNotShownByTheProjection() {
        assertEquals(CardBridge.project(CardTest.shared()).notes, CardBridge.project(withAttachment()).notes);
        assertDoesNotThrow(() -> CardBridge.project(withAttachment()));
    }

    @Test void voidingItWithTheExistingVoidRecordHidesItEverywhere() {
        Card a = withAttachment(), b = withAttachment();
        a.voidEntry(A, T + 130_000, "devP:1", "removed");
        Card[] both = CardTest.exchange(a, b);
        assertEquals(both[0], both[1]);
        assertTrue(both[0].live("att").isEmpty(), "a voided attachment is not live");
        assertTrue(CardCodec.encode(both[0]).contains("<att "), "the voided record stays in the card");
    }

    @Test void elementTextIsDroppedSoEverythingMustBeAnAttribute() {
        String xml = CardCodec.encode(CardTest.shared()).replace("</" + CardCodec.DETAIL + ">",
                "<att d='devP:1' t='" + T + "' sha='" + SHA + "'>text</att></" + CardCodec.DETAIL + ">");
        assertFalse(CardCodec.encode(CardCodec.decode(xml)).contains(">text<"));
    }
}
