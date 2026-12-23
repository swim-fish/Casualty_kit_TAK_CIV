package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.Collections;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Photo;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;
import io.github.vipersq.casualtykit.core.crdt.CardCot;
import io.github.vipersq.casualtykit.core.store.Draft;

/** Photo files of the running plugin: they stay while a card or a draft names them, and go with the last one. */
@RunWith(InPlugin.class)
public class AttachmentFlowTest {
    private static final String A = Live.PREFIX + "PHOTO-A", B = Live.PREFIX + "PHOTO-B", INCIDENT = "TEST-PHOTO-INC";
    private static final Live.Change NONE = c -> { };
    private File dir;

    @Before public void cards() throws Exception {
        Live.begin();
        dir = InAtak.emptyFolder("photo-flow");
        for (String uid : new String[] { A, B }) Live.newCard(uid, uid.equals(A) ? "TSTPH01" : "TSTPH02", c -> { c.incident = INCIDENT; c.precedence = Tccc.Precedence.URGENT; });
    }

    @After public void clean() throws Exception {
        try { Live.end(); } finally { InAtak.delete(dir); }
    }

    /** A file made for the open form of {@code uid}. */
    private Photo made(String uid, int colour) throws Exception {
        Bitmap b = Bitmap.createBitmap(90, 60, Bitmap.Config.ARGB_8888);
        b.eraseColor(colour);
        File in = new File(dir, "in.png");
        try (OutputStream os = new FileOutputStream(in)) { b.compress(Bitmap.CompressFormat.PNG, 95, os); }
        Photo p = Live.addPhoto(uid, in);
        assertTrue(Live.hasPhoto(p.sha));
        return p;
    }

    private static Live.Change with(Photo p) { return c -> c.photos.add(p); }
    private static Live.Change without(Photo p) { return c -> c.photos.removeIf(x -> x.sha.equals(p.sha)); }

    /** The card as another device edits it, received here. */
    private static void received(String uid, Live.Change change) throws Exception { Live.receive(Live.edited(Live.card(uid), "TEST-DEVICE-B", "MEDIC-B", change)); }

    /** A photo on the card, its form closed. */
    private Photo saved(String uid, int colour) throws Exception {
        Photo p = made(uid, colour);
        received(uid, with(p));
        Live.releasePhotos(uid);
        assertTrue("on the card", Live.keepsPhoto(p.sha));
        return p;
    }

    private static void draft(String uid, Live.Change change) throws Exception {
        Card base = Live.card(uid);
        Casualty c = CardBridge.project(base);
        change.on(c);
        Live.keepDraft(new Draft(uid, CardCot.toCot(base, 0L, 0L), Draft.textOf(c), Collections.<String, String>emptyMap(), false, 1, 2));
    }

    @Test public void aPhotoTakenOffOrAWithdrawnCardLosesItsFile() throws Exception {
        Photo one = saved(A, 0xff101010), two = saved(A, 0xff202020);
        received(A, without(one));
        assertFalse(Live.keepsPhoto(one.sha));
        assertTrue(Live.keepsPhoto(two.sha));
        Card gone = Live.card(A);
        gone.voidCard("TEST-DEVICE-B", System.currentTimeMillis(), "withdrawn");
        Live.receive(gone);
        assertFalse(Live.keepsPhoto(two.sha));
    }

    @Test public void aFileTwoCardsNameStaysForTheOther() throws Exception {
        Photo p = saved(A, 0xff303030);
        received(B, with(p));
        Live.forget(A);
        assertTrue(Live.keepsPhoto(p.sha));
        Live.forget(B);
        assertFalse(Live.keepsPhoto(p.sha));
    }

    @Test public void aFormGivenUpLosesItsPhoto() throws Exception {
        Photo p = made(A, 0xff404040);
        assertTrue("while the form is open", Live.keepsPhoto(p.sha));
        Live.releasePhotos(A);
        assertFalse(Live.keepsPhoto(p.sha));
    }

    @Test public void aDraftKeepsItsPhotoUntilGivenUpOrRemovedWithItsIncident() throws Exception {
        for (int i = 0; i < 2; i++) {
            Photo own = made(A, 0xff505050 + i);
            draft(A, with(own));
            Live.releasePhotos(A);
            assertTrue(Live.keepsPhoto(own.sha));
            if (i == 0) Live.dropDraft(A); else Live.deleteIncident(INCIDENT);
            assertFalse(Live.keepsPhoto(own.sha));
        }
        assertNull("the incident went", Live.card(B));
    }

    @Test public void aSavedDraftHandsItsPhotoToTheCard() throws Exception {
        Photo p = made(A, 0xff606060);
        draft(A, with(p));
        Live.releasePhotos(A);
        received(A, with(p));
        Live.dropDraft(A);
        assertTrue(Live.keepsPhoto(p.sha));
    }

    @Test public void aWithdrawnCardsDraftKeepsOnlyItsOwn() throws Exception {
        Photo cards = saved(A, 0xff707070), own = made(A, 0xff717171);
        draft(A, with(own));
        Live.releasePhotos(A);
        Card gone = Live.card(A);
        gone.voidCard("TEST-DEVICE-B", System.currentTimeMillis(), "withdrawn");
        Live.receive(gone);
        assertFalse(Live.keepsPhoto(cards.sha));
        assertTrue(Live.keepsPhoto(own.sha));
        Live.dropDraft(A);
        assertFalse(Live.keepsPhoto(own.sha));
    }

    @Test public void aStartKeepsWhatIsNeededAndSweepsTheRest() throws Exception {
        Photo card = saved(A, 0xff808080), draft = made(B, 0xff818181), open = made(B, 0xff828282), damaged = made(B, 0xff838383);
        draft(B, with(draft));
        // A draft that cannot be read: its photo is not taken for unused.
        String bad = Live.PREFIX + "PHOTO-BAD";
        Live.storeDraft(new Draft(bad, "", "<cut short sha=\"" + damaged.sha + "\"", Collections.<String, String>emptyMap(), true, 1, 2));
        try {
            Live.restart();
            assertTrue("on a card", Live.keepsPhoto(card.sha));
            assertTrue("in a draft", Live.keepsPhoto(draft.sha));
            assertTrue("in a draft that cannot be read", Live.keepsPhoto(damaged.sha));
            assertFalse("only the form had it, and it was not kept", Live.keepsPhoto(open.sha));
            assertEquals(1, Live.casualty(A).photos.size());
        } finally {
            Live.removeStoredDraft(bad);
        }
        Live.restart();
        assertFalse(Live.keepsPhoto(damaged.sha));
        assertTrue(Live.keepsPhoto(card.sha));
    }

    /** As in a run that could not open the database: what the cards and drafts in it need is not known. */
    @Test public void nothingIsDeletedWhileNotEveryCardIsKnown() throws Exception {
        Photo p = saved(A, 0xffa0a0a0);
        Live.photosKnown(false);
        received(A, without(p));
        assertTrue(Live.keepsPhoto(p.sha));
        Live.restart();
        assertFalse("the next start sees to it", Live.keepsPhoto(p.sha));
    }

    /** As after an update from 0.7.6, whose summaries know no photos. */
    @Test public void summariesMadeAgainStillNameThePhotos() throws Exception {
        Photo p = saved(A, 0xff909090);
        String before = Live.stored(A).canonical();
        Live.dropSummaries();
        Live.restart();
        assertTrue(Live.keepsPhoto(p.sha));
        assertEquals("the card is as it was", before, Live.stored(A).canonical());
        received(A, NONE);
        assertEquals(p.sha, Live.casualty(A).photos.get(0).sha);
        Live.forget(A);
        assertFalse(Live.keepsPhoto(p.sha));
    }
}
