package io.github.vipersq.casualtykit.core;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static io.github.vipersq.casualtykit.core.PhotoDelivery.State.*;
import static org.junit.jupiter.api.Assertions.*;

/** What the sender of photos may say of them, and the receipts it believes. */
class PhotoDeliveryTest {
    private static final String ID = "0f8fad5b-d9cb-469f-a165-70867728950e", OTHER = "7c9e6679-7425-40de-944b-e07fc1f90ae7";

    private static PhotoReceipt kept(String from, int n) { return new PhotoReceipt(ID, from, n, 0, 0, 0, 0, 0); }
    private static PhotoDelivery to(int photos, String... contacts) { return new PhotoDelivery(ID, photos, Arrays.asList(contacts), 0); }
    private static String cot(PhotoReceipt r) throws Exception { return r.toCot(1_000_000, 60_000); }

    @Test void aReceiptComesOutAsItWentIn() throws Exception {
        PhotoReceipt r = PhotoReceipt.fromCot(cot(new PhotoReceipt(ID, "ANDROID-a\"<&'b", 1, 2, 3, 4, 5, 6)));
        assertEquals(ID, r.packageId);
        assertEquals("ANDROID-a\"<&'b", r.from);
        assertArrayEquals(new int[] { 1, 2, 3, 4, 5, 6, 21 }, new int[] { r.kept, r.waiting, r.full, r.noSpace, r.tooMany, r.unusable, r.total() });
    }

    @Test void whatAServerAddsDoesNotMatter() throws Exception {
        String xml = cot(kept("A", 1)).replace("<detail>", "<detail><_flow-tags_ TAK-Server-1=\"x\"/><marti><dest callsign=\"B\"/></marti>");
        assertNotNull(PhotoReceipt.fromCot(xml));
    }

    @Test void anythingElseIsNoReceipt() throws Exception {
        String good = cot(kept("ANDROID-1", 1));
        assertNotNull(PhotoReceipt.fromCot(good));
        String[][] changes = {
                { PhotoReceipt.TYPE, "t-x-caskit-digest" }, { "v=\"1\"", "v=\"2\"" }, { ID + "\" ", "x\" " }, { "from=\"ANDROID-1\"", "from=\"\"" },
                { "from=\"ANDROID-1\"", "from=\"" + new String(new char[129]).replace('\0', 'a') + "\"" }, { "from=\"ANDROID-1\"", "from=\"a&#10;b\"" },
                { "kept=\"1\"", "kept=\"-1\"" }, { "kept=\"1\"", "kept=\"51\"" }, { "kept=\"1\"", "kept=\"999\"" }, { "kept=\"1\"", "kept=\"\"" }, { "kept=\"1\"", "" },
                { "full=\"0\"", "full=\"0x1\"" }, { "full=\"0\"", "full=\"50\"" }, { "<detail>", "<detail><" + PhotoReceipt.DETAIL + "/>" }, { "</event>", "" },
                { "<detail>", "<detail>" + new String(new char[20_000]).replace('\0', ' ') } };
        for (String[] c : changes) {
            String bad = good.replaceAll(java.util.regex.Pattern.quote(c[0]), java.util.regex.Matcher.quoteReplacement(c[1]));
            assertNotEquals(good, bad, c[0]);
            assertNull(PhotoReceipt.fromCot(bad), c[0] + " -> " + (c[1].length() > 60 ? "long" : c[1]));
        }
        assertNull(PhotoReceipt.fromCot(null));
        assertNull(PhotoReceipt.fromCot("no xml"));
        // Only the detail of the event itself counts.
        assertNull(PhotoReceipt.fromCot(good.replace("<detail>", "<detail><a>").replace("</detail>", "</a></detail>")));
    }

    @Test void whatCannotBeReadIsNotSent() {
        assertThrows(IllegalArgumentException.class, () -> cot(new PhotoReceipt("..", "A", 1, 0, 0, 0, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> cot(kept("", 1)));
        assertThrows(IllegalArgumentException.class, () -> cot(kept("A", 51)));
    }

    @Test void deliveredIsNotKept() {
        PhotoDelivery d = to(2, "A");
        assertTrue(d.ended("A", true, 1000));
        assertTrue(d.sent(), "the package can go");
        assertTrue(d.toTell(1000 + PhotoDelivery.ANSWER_MS - 1).isEmpty(), "an answer may still come");
        List<PhotoDelivery.Word> w = d.toTell(1000 + PhotoDelivery.ANSWER_MS);
        assertEquals(1, w.size());
        assertEquals(DELIVERED, w.get(0).state);
        assertNull(w.get(0).receipt);
        assertTrue(d.toTell(1000 + 2 * PhotoDelivery.ANSWER_MS).isEmpty(), "told once");
    }

    @Test void aLateAnswerIsStillTold() {
        PhotoDelivery d = to(2, "A");
        d.ended("A", true, 0);
        d.toTell(PhotoDelivery.ANSWER_MS);
        assertFalse(d.over(PhotoDelivery.ANSWER_MS));
        assertTrue(d.answer(kept("A", 2)));
        assertEquals(ANSWERED, d.toTell(PhotoDelivery.ANSWER_MS + 1).get(0).state);
        assertTrue(d.over(PhotoDelivery.ANSWER_MS + 1));
    }

    @Test void anAnswerCanComeBeforeAtakSaysItIsDelivered() {
        PhotoDelivery d = to(1, "A");
        assertTrue(d.answer(kept("A", 1)));
        assertFalse(d.sent(), "ATAK may still read the package");
        assertEquals(ANSWERED, d.toTell(5).get(0).state);
        d.ended("A", false, 6);
        assertTrue(d.toTell(7).isEmpty(), "that it was kept stands");
        assertTrue(d.over(7));
    }

    @Test void theSameOutcomeIsToldOfAllAtOnce() {
        PhotoDelivery d = to(3, "A", "B", "C", "D", "E");
        d.onlyTo(Arrays.asList("A", "B", "C", "D"), 0);
        for (String c : new String[] { "A", "B", "C" }) d.ended(c, true, 0);
        d.answer(kept("A", 3));
        d.answer(new PhotoReceipt(ID, "B", 0, 0, 3, 0, 0, 0));
        assertTrue(d.toTell(1).isEmpty(), "D is still being sent to");
        d.ended("D", false, 1);
        d.answer(kept("C", 3));
        List<PhotoDelivery.Word> w = d.toTell(2);
        assertEquals(3, w.size());
        assertEquals(Arrays.asList("A", "C"), w.get(0).contacts);
        assertEquals(3, w.get(1).receipt.full);
        assertEquals(FAILED, w.get(2).state);
        assertEquals(Arrays.asList("D", "E"), w.get(2).contacts);
    }

    @Test void onlyTheFirstReceiptOfAContactItWentToCounts() {
        PhotoDelivery d = to(2, "A", "B");
        assertFalse(d.answer(kept("X", 2)), "not sent to it");
        assertFalse(d.answer(new PhotoReceipt(OTHER, "A", 2, 0, 0, 0, 0, 0)), "another package");
        assertFalse(d.answer(kept("A", 3)), "more than were sent");
        assertTrue(d.answer(new PhotoReceipt(ID, "A", 0, 0, 2, 0, 0, 0)));
        assertFalse(d.answer(kept("A", 2)), "a second one");
        d.ended("A", true, 0);
        d.ended("B", false, 0);
        List<PhotoDelivery.Word> w = d.toTell(1);
        assertEquals(2, w.get(0).receipt.full);
        assertFalse(d.ended("A", false, 2), "ended once");
        assertFalse(d.ended(null, true, 2));
    }

    @Test void aContactThatCannotBeReachedHoldsUpNobodyAndIsNotKnown() {
        PhotoDelivery d = to(1, "A", "B");
        d.ended("A", true, 10);
        d.answer(kept("A", 1));
        assertTrue(d.toTell(20).isEmpty());
        List<PhotoDelivery.Word> w = d.toTell(PhotoDelivery.ANSWER_MS);
        assertEquals(1, w.size(), "only what is known");
        assertEquals(Arrays.asList("A"), w.get(0).contacts);
        assertTrue(d.toTell(PhotoDelivery.SEND_MS - 1).isEmpty());
        w = d.toTell(PhotoDelivery.SEND_MS);
        assertEquals(SENDING, w.get(0).state);
        assertEquals(Arrays.asList("B"), w.get(0).contacts);
        assertFalse(d.sent(), "ATAK may still read the package");
        assertTrue(d.toTell(PhotoDelivery.SEND_MS + 1).isEmpty(), "told once");
        d.ended("B", true, PhotoDelivery.SEND_MS + 2);
        assertTrue(d.toTell(PhotoDelivery.SEND_MS + 3).isEmpty(), "it may answer now");
        d.answer(kept("B", 1));
        assertEquals(ANSWERED, d.toTell(PhotoDelivery.SEND_MS + 4).get(0).state);
    }

    @Test void itIsForgottenAfterAWhile() {
        PhotoDelivery d = to(1, "A");
        assertFalse(d.over(Long.MAX_VALUE / 2), "ATAK is still at it");
        d.ended("A", true, 0);
        assertFalse(d.over(PhotoDelivery.FORGET_MS - 1));
        assertTrue(d.over(PhotoDelivery.FORGET_MS));
        assertEquals(Collections.emptyList(), to(1).toTell(0));
    }
}
