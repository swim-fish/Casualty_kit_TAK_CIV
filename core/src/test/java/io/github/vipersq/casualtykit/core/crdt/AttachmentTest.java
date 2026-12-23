package io.github.vipersq.casualtykit.core.crdt;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Photo;
import io.github.vipersq.casualtykit.core.store.Draft;
import io.github.vipersq.casualtykit.core.store.Summary;

/**
 * Photos on a card (AT16 of {@code docs/plans/photo-attachments.md}). A photo may only leave a card
 * because someone removed it, and one that was removed may not come back by itself.
 */
class AttachmentTest {
    static final String A = "devA", B = "devB", C = "devC";
    static final long T = CardBridgeTest.T;
    static final String S1 = sha('1'), S2 = sha('2'), S3 = sha('3');

    static String sha(char c) { char[] a = new char[64]; Arrays.fill(a, c); return new String(a); }
    static Photo photo(long t, String sha, String cap) { return new Photo(t, sha, 284113, 1600, 1200, cap); }

    /** A saved card with two photos, the first with a caption. */
    static Card base() {
        return CardBridgeTest.edit(RebaseTest.base(), RebaseTest.base(), A, T + 10, c -> {
            c.photos.add(photo(T + 1, S1, "L thigh"));
            c.photos.add(photo(T + 2, S2, ""));
        });
    }
    static Card edit(Card card, String dev, long now, CardBridgeTest.Change change) { return CardBridgeTest.edit(card, card, dev, now, change); }
    static CardBridgeTest.Change caption(String sha, String cap) {
        return c -> { for (int i = 0; i < c.photos.size(); i++) if (c.photos.get(i).sha.equals(sha)) c.photos.set(i, c.photos.get(i).withCaption(cap)); };
    }
    static CardBridgeTest.Change remove(String sha) { return c -> c.photos.removeIf(p -> p.sha.equals(sha)); }

    /** The photos every device shows for {@code c}, as hash digit and caption. */
    static List<String> shown(Card c) {
        List<String> out = new ArrayList<>();
        for (Photo p : CardBridge.project(c).photos) out.add(p.sha.charAt(0) + ":" + p.caption);
        return out;
    }
    /** Merges both ways round and checks that both devices hold and show the same. */
    static Card both(Card a, Card b) {
        Card ab = Card.merge(a, b), ba = Card.merge(b, a);
        assertEquals(ab.canonical(), ba.canonical());
        assertEquals(shown(ab), shown(ba));
        // Sent and read back.
        assertEquals(shown(ab), shown(CardCodec.decode(CardCodec.encode(ab))));
        return ab;
    }

    // ------------------------------------------------------------ nothing goes by itself

    @Test void aSavedPhotoIsOnTheCardWithAllItsFacts() {
        Card c = CardCodec.decode(CardCodec.encode(base()));
        Photo p = CardBridge.project(c).photos.get(0);
        assertEquals(T + 1, p.time); assertEquals(S1, p.sha); assertEquals(284113, p.size);
        assertEquals(1600, p.width); assertEquals(1200, p.height); assertEquals("L thigh", p.caption);
        assertEquals(Arrays.asList("1:L thigh", "2:"), shown(c));
        assertEquals("devA-CS", CardBridge.author(c, c.live(Entry.ATT).get(0)));
    }

    /** {@code edit} copies the form through its text, as opening a card does. */
    @Test void openingAndSavingWithoutAChangeWritesNothing() {
        Card c = base();
        assertEquals(c.canonical(), edit(c, B, T + 50, x -> { }).canonical().replaceAll("(?m)^cs devB .*\n", ""));
    }

    @Test void theFormOfAListedCardHoldsThePhotos() {
        Casualty listed = Summary.decode(Summary.of(base()).encode()).casualty;
        Card out = base();
        CardBridge.applyEdit(out, base(), CardBridgeTest.copy(listed), A, "MEDIC-A", T + 50);
        assertEquals(base().entries, out.entries);
    }

    @Test void aDraftKeepsThePhotosAndANewOne() {
        Card c = base();
        Casualty form = RebaseTest.form(c, x -> { x.photos.add(photo(T + 40, S3, "new")); x.photos.remove(1); });
        Draft d = DraftTest.keep(c, form, DraftTest.NONE);
        assertEquals(CardBridge.held(form), CardBridge.held(d.casualty()));
        Card saved = DraftTest.save(DraftTest.open(d, c), c);
        assertEquals(Arrays.asList("1:L thigh", "3:new"), shown(saved));
        assertEquals(c.live(Entry.ATT).get(0), saved.live(Entry.ATT).get(0), "the photo not touched keeps its record");
    }

    @Test void aPhotoAloneIsAnEdit() {
        Casualty was = CardBridge.project(base());
        for (CardBridgeTest.Change change : Arrays.asList(remove(S1), caption(S1, "x"), (CardBridgeTest.Change) x -> x.photos.add(photo(T, S3, "")))) {
            Casualty c = CardBridge.project(base());
            change.to(c);
            assertNotEquals(CardBridge.held(was), CardBridge.held(c));
        }
    }

    // ------------------------------------------------------------ edits from two sides

    @Test void photosAddedOnBothSidesStay() {
        Card b = base();
        Card m = both(edit(b, A, T + 50, c -> c.photos.add(photo(T + 40, S3, "a"))),
                edit(b, B, T + 60, c -> c.photos.add(photo(T + 41, sha('4'), "b"))));
        assertEquals(Arrays.asList("1:L thigh", "2:", "3:a", "4:b"), shown(m));
    }

    @Test void theSamePhotoAddedTwiceShowsOnceWithItsCaption() {
        Card b = base();
        Card with = edit(b, A, T + 50, c -> c.photos.add(photo(T + 40, S3, "said")));
        Card without = edit(b, B, T + 60, c -> c.photos.add(photo(T + 41, S3, "")));
        Card m = both(with, without);
        assertEquals(Arrays.asList("1:L thigh", "2:", "3:said"), shown(m));
        // Removing it takes both records off, or it would show again from the other one.
        assertEquals(Arrays.asList("1:L thigh", "2:"), shown(edit(m, C, T + 70, remove(S3))));
    }

    @Test void aCaptionChangeKeepsThePhotoItsPlaceAndItsAuthor() {
        Card c = edit(base(), B, T + 50, caption(S1, "R thigh"));
        assertEquals(Arrays.asList("1:R thigh", "2:"), shown(c));
        Entry e = c.live(Entry.ATT).get(0);
        assertEquals(T + 1, e.time);
        assertEquals("devA", c.original(e).dot.device);
        c = edit(c, A, T + 60, caption(S1, ""));
        assertEquals(Arrays.asList("1:", "2:"), shown(c));
        assertEquals("devA", c.original(c.live(Entry.ATT).get(0)).dot.device);
    }

    /** Whichever device's id is the greater, and with the later caption on either side. */
    @ParameterizedTest @ValueSource(longs = { -20, 20 })
    void ofTwoCaptionsTheOneWrittenLastShows(long later) {
        Card b = base();
        Card m = both(edit(b, A, T + 100, caption(S1, "from A")), edit(b, B, T + 100 + later, caption(S1, "from B")));
        assertEquals(Arrays.asList(later > 0 ? "1:from B" : "1:from A", "2:"), shown(m));
        assertEquals(2, m.live(Entry.ATT).size());
        assertTrue(Summary.conflicts(m).isEmpty());
        // Clearing the caption is the last word too, and one more change replaces both.
        m = both(edit(b, A, T + 100, caption(S1, "from A")), edit(b, B, T + 100 + Math.abs(later), caption(S1, "")));
        assertEquals(Arrays.asList("1:", "2:"), shown(m));
        assertEquals(Arrays.asList("1:both", "2:"), shown(edit(m, C, T + 10, caption(S1, "both"))));
    }

    @ParameterizedTest @ValueSource(longs = { -20, 20 })
    void removingWinsOverACaptionChangedMeanwhile(long later) {
        Card b = base();
        Card m = both(edit(b, A, T + 100, remove(S1)), edit(b, B, T + 100 + later, caption(S1, "still here")));
        assertEquals(Collections.singletonList("2:"), shown(m));
        // The device that removed it had a newer caption than the one the other side changed.
        Card again = edit(b, A, T + 90, caption(S1, "second"));
        m = both(edit(again, A, T + 100, remove(S1)), edit(b, B, T + 100 + later, caption(S1, "from the first")));
        assertEquals(Collections.singletonList("2:"), shown(m));
        // And a chain of captions on the other side.
        Card chain = edit(edit(b, B, T + 101, caption(S1, "x")), C, T + 102, caption(S1, "y"));
        assertEquals(Collections.singletonList("2:"), shown(both(edit(b, A, T + 100, remove(S1)), chain)));
    }

    @Test void aRemovedPhotoCanBeAddedAgain() {
        Card c = edit(base(), A, T + 50, remove(S1));
        c = edit(c, A, T + 60, x -> x.photos.add(photo(T + 55, S1, "again")));
        assertEquals(Arrays.asList("2:", "1:again"), shown(c));
        assertEquals(Collections.singletonList("2:"), shown(edit(c, B, T + 70, remove(S1))));
    }

    // ------------------------------------------------------------ a draft on a changed card

    @Test void aDraftIsMovedOntoACardWhosePhotosChanged() {
        Card b = base();
        Card now = edit(edit(b, B, T + 50, remove(S2)), B, T + 60, c -> c.photos.add(photo(T + 55, sha('4'), "theirs")));
        Rebase r = new Rebase(b, RebaseTest.form(b, c -> c.photos.add(photo(T + 40, S3, "mine"))), RebaseTest.NONE, now, T + 4000);
        assertTrue(r.edited);
        assertTrue(r.clashes.isEmpty());
        assertEquals(Collections.singletonList(Entry.ATT), r.updated);
        Card saved = RebaseTest.save(r, now);
        assertEquals(Arrays.asList("1:L thigh", "3:mine", "4:theirs"), shown(saved));
        both(saved, now);
    }

    @Test void aCaptionInADraftDoesNotBringBackAPhotoRemovedMeanwhile() {
        Card b = base(), now = edit(b, B, T + 50, remove(S1));
        Rebase r = new Rebase(b, RebaseTest.form(b, caption(S1, "mine")), RebaseTest.NONE, now, T + 4000);
        assertFalse(r.edited);
        assertEquals(Collections.singletonList("2:"), shown(RebaseTest.save(r, now)));
    }

    // ------------------------------------------------------------ whose file it is

    @Test void aCardNeedsItsPhotosUntilItIsWithdrawn() {
        Card c = edit(base(), A, T + 50, remove(S2));
        assertEquals(new java.util.HashSet<>(Arrays.asList(S1)), Summary.of(c).photos());
        c.voidCard(A, T + 60, "withdrawn");
        assertTrue(Summary.of(c).photos().isEmpty());
    }

    @Test void aDraftNeedsOnlyThePhotosTheCardDidNotHave() {
        Card c = base();
        Casualty form = RebaseTest.form(c, x -> { x.photos.add(photo(T + 40, S3, "new")); x.photos.remove(1); });
        assertEquals(Collections.singleton(S3), DraftTest.keep(c, form, DraftTest.NONE).photos());
        assertTrue(DraftTest.keep(c, CardBridge.project(c), DraftTest.NONE).photos().isEmpty());
        // Never saved: all of them. The card it started from cannot be read: none is given up.
        String text = Draft.textOf(form);
        assertEquals(2, new Draft(form.uid, "", text, DraftTest.NONE, true, T, T).photos().size());
        assertEquals(2, new Draft(form.uid, "<damaged", text, DraftTest.NONE, false, T, T).photos().size());
    }

    @Test void theHashesInATextThatCannotBeReadAreFound() {
        assertEquals(new java.util.HashSet<>(Arrays.asList(S1, S2)), Photo.shasIn("<x v='9' a=\"" + S1 + "\"/>" + S2));
        assertTrue(Photo.shasIn(S1 + "1 " + S1.substring(1) + " " + sha('A')).isEmpty());
        String all = CardCodec.encode(base());
        assertEquals(new java.util.HashSet<>(Arrays.asList(S1, S2)), Photo.shasIn(all.substring(0, all.length() - 5)));
    }

    // ------------------------------------------------------------ what others may send

    @Test void aKindOfFileThisVersionDoesNotKnowIsKeptAndNotShown() {
        Card c = base();
        c.add(B, T + 20, Entry.ATT, Card.attrs("sha", S3, "size", "5", "mime", "video/mp4", "kind", "video", "len", "12"));
        assertEquals(Arrays.asList("1:L thigh", "2:"), shown(c));
        Card out = edit(c, A, T + 50, x -> { x.notes = "edited"; x.photos.clear(); });
        assertTrue(shown(out).isEmpty());
        assertEquals("12", out.live(Entry.ATT).get(0).get("len"));
    }

    @Test void whatALaterVersionSaysAboutAPhotoOutlivesACaptionChange() {
        Card c = base();
        c.add(B, T + 20, Entry.ATT, Card.attrs("sha", S3, "size", "5", "mime", Photo.JPEG, "kind", Photo.KIND, "w", "1", "h", "1", "marks", "0.1,0.2"));
        Card out = edit(c, A, T + 50, caption(S3, "x"));
        assertEquals(Arrays.asList("1:L thigh", "2:", "3:x"), shown(out));
        assertEquals("0.1,0.2", out.live(Entry.ATT).get(2).get("marks"));
    }

    /** The hash names a file on this device, so nothing else may pass for one. */
    @Test void aHashThatIsNoHashGivesNoPhoto() {
        Card c = base();
        for (String bad : new String[] { "", "../../../../cards.sqlite", S3.substring(1), S3 + "3", sha('G'), sha('A'), S3.substring(3) + "/.." })
            c.add(B, T + 20, Entry.ATT, Card.attrs("sha", bad, "size", "5", "mime", Photo.JPEG, "kind", Photo.KIND));
        assertEquals(Arrays.asList("1:L thigh", "2:"), shown(c));
        assertThrows(IllegalArgumentException.class, () -> photo(T, "../x", ""));
        assertEquals(Arrays.asList("1:L thigh", "2:"), shown(edit(c, A, T + 50, x -> { })));
    }

    @Test void recordsThatReplaceEachOtherDoNotHang() {
        Card c = new Card("CASKIT-LOOP");
        c.put(new Entry(new Dot(B, 1), Entry.ATT, T, Card.attrs("sha", S1, "mime", Photo.JPEG, "kind", Photo.KIND, "over", "devB:2")));
        c.put(new Entry(new Dot(B, 2), Entry.ATT, T, Card.attrs("sha", S1, "mime", Photo.JPEG, "kind", Photo.KIND, "over", "devB:1")));
        c.voidEntry(A, T, "devX:9", Entry.REMOVED);
        assertEquals(1, shown(c).size());
        c.voidEntry(A, T, "devB:1", Entry.REMOVED);
        assertTrue(shown(c).isEmpty());
    }

    // ------------------------------------------------------------ captions

    @Test void aCaptionIsOneShortLineThatCanBeWritten() {
        assertEquals("", Photo.caption(null));
        assertEquals("a b c", Photo.caption("  a\n\tb \u0000 c  "));
        assertEquals("\u5DE6\u5927\u817F", Photo.caption("\u5DE6\u5927\u817F"));
        String face = new String(Character.toChars(0x1F915));
        String longOne = String.join("", Collections.nCopies(100, face));
        assertEquals(80, Photo.caption(longOne).codePointCount(0, Photo.caption(longOne).length()));
        assertEquals("ab", Photo.caption("a\uD83Eb\uFFFF"));
        String words = Photo.caption(String.join(" ", Collections.nCopies(60, "a")));
        assertTrue(words.length() <= 80 && words.equals(words.trim()), words);
        assertEquals(words, Photo.caption(words));
        Card c = edit(base(), A, T + 50, caption(S1, "<\"&'> " + face));
        assertEquals("1:<\"&'> " + face, shown(CardCodec.decode(CardCodec.encode(c))).get(0));
    }

    /** Ten photos with long captions, and the card still goes in one event (65,536 bytes at most). */
    @Test void aFullSetOfPhotosFitsAnEvent() {
        Card c = edit(RebaseTest.base(), A, T + 50, x -> {
            for (int i = 0; i < Photo.MAX_PER_CARD; i++) x.photos.add(photo(T + i, sha((char) ('0' + i)), String.join("", Collections.nCopies(80, "\u5DE6"))));
        });
        int more = CardCodec.encode(c).getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                - CardCodec.encode(RebaseTest.base()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        assertTrue(more < 6000, more + " bytes");
    }
}
