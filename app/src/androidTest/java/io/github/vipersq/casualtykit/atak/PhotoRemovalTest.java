package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.graphics.Bitmap;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Photo;
import io.github.vipersq.casualtykit.core.crdt.CardCot;
import io.github.vipersq.casualtykit.core.store.Draft;

/**
 * The removals of photos in Settings. They take every photo on the device that fits, not only those
 * of the test, so nothing is run where there are others.
 */
@RunWith(InPlugin.class)
public class PhotoRemovalTest {
    private static final String A = Live.PREFIX + "RM-A", B = Live.PREFIX + "RM-B", C = Live.PREFIX + "RM-C", ROSTER_A = "TSTRM01", ROSTER_B = "TSTRM02";
    private static final long DAY = 24L * 60 * 60 * 1000;
    private File dir;
    /** Whether the test ran, so that there is something of it to remove. */
    private boolean ours;

    @Before public void cards() throws Exception {
        Live.begin();
        Live.keepsPhoto(String.format("%064x", 0));
        for (String name : Live.inPhotoFolder("")) assumeTrue("there are photos on this device that are not of a test", !name.endsWith(".jpg"));
        assumeTrue("photos wait for a card on this device", Live.inPhotoFolder("incoming").isEmpty());
        ours = true;
        dir = InAtak.emptyFolder("photo-removal");
        Live.newCard(A, ROSTER_A, null);
        Live.newCard(B, ROSTER_B, null);
        Live.newCard(C, "TSTRM03", null);
    }

    @After public void clean() throws Exception {
        if (!ours) return;
        Live.photosKnown(true);
        Live.releasePhotos("making");
        try { Live.end(); } finally { InAtak.delete(dir); }
        Live.keepsPhoto(String.format("%064x", 0));
        for (String name : Live.inPhotoFolder("")) assertFalse(name, name.endsWith(".jpg"));
        assertEquals(Collections.emptyList(), Live.inPhotoFolder("incoming"));
        assertEquals("counted right through all of it", 0, Live.photosUsed());
    }

    private File picture(int colour) throws Exception {
        File f = new File(dir, Integer.toHexString(colour) + ".png");
        Bitmap b = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888);
        b.eraseColor(colour);
        try (OutputStream os = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, os); }
        b.recycle();
        return f;
    }

    /** A photo with its file here, held by a form until it is released. */
    private Photo here(String form, int colour, int daysAgo) throws Exception {
        Photo p = Live.addPhoto(form, picture(colour));
        return aged(p, daysAgo);
    }

    private static Photo aged(Photo p, int daysAgo) { return new Photo(System.currentTimeMillis() - daysAgo * DAY, p.sha, p.size, p.width, p.height, p.caption); }

    private static void onCard(String uid, Photo... ps) throws Exception {
        Live.receive(Live.edited(Live.card(uid), "TEST-DEVICE-B", "MEDIC-B", c -> c.photos.addAll(Arrays.asList(ps))));
        Live.releasePhotos(uid);
        for (Photo p : ps) assertTrue(Live.keepsPhoto(p.sha));
    }

    private static void inDraft(String uid, Photo p) throws Exception {
        Casualty form = Live.casualty(uid);
        form.photos.add(p);
        Live.keepDraft(new Draft(uid, CardCot.toCot(Live.card(uid), 0L, 0L), Draft.textOf(form), new HashMap<>(), false, 1000, 1000));
        Live.releasePhotos("draft");
        assertTrue(Live.keepsPhoto(p.sha));
    }

    private static void asks(String... inTitle) throws Exception { Live.waitFor(TextView.class, Live.has(inTitle), inTitle[0]); }

    private static void said(int id, Object... args) throws Exception { Live.said(InAtak.texts(id, args)); }

    private static void pickAge(int days) throws Exception {
        Live.tap(R.string.photos_remove_old);
        String[] t = InAtak.texts(R.string.photos_older, days, "");
        Live.tap(TextView.class, Live.has(t), t[0]);
    }

    @Test public void oldPhotosGoFromThisDeviceAndTheCardsStay() throws Exception {
        Photo old = here(A, 0xff101010, 100), shared = here(A, 0xff202020, 200), recent = here(B, 0xff303030, 40),
                besideADraft = here(C, 0xff353535, 300), drafted = here("draft", 0xff404040, 300);
        onCard(A, old, shared);
        // Another card says it is new.
        onCard(B, aged(shared, 1), recent);
        // Someone is still at work on this one.
        onCard(C, besideADraft);
        inDraft(C, drafted);
        List<String> cards = Live.storedHashes();
        String draft = Live.draft(C).form;

        MessagesTest.settings();
        pickAge(180);
        said(R.string.photos_none_old, 180);
        pickAge(90);
        asks("1 photo, 1 MB", "1 張照片，1 MB");
        Live.tap(R.string.cancel);
        assertTrue("cancelled", Live.keepsPhoto(old.sha));
        pickAge(30);
        asks("2 photos, 1 MB", "2 張照片，1 MB");
        Live.tap(R.string.cancel);
        pickAge(90);
        asks("1 photo, 1 MB", "1 張照片，1 MB");
        Live.tap(R.string.remove);
        Live.said("Removed from this device: 1 photo,", "已從此裝置移除：1 張照片");
        assertFalse(Live.keepsPhoto(old.sha));
        for (Photo p : new Photo[] { shared, recent, besideADraft, drafted }) assertTrue(Live.hasPhoto(p.sha));
        assertEquals("the stored cards are as they were", cards, Live.storedHashes());
        assertEquals(draft, Live.draft(C).form);

        Live.openCard(A, ROSTER_A);
        Live.waitPart(R.string.photo_not_here);
        assertNull("opening it is no edit", Live.draft(A));
        // Sent here again.
        AttachmentStore sender = new AttachmentStore(new File(dir, "sender"), Collections::emptySet, () -> 800_000_000);
        assertEquals(old.sha, sender.add("X", picture(0xff101010), 1).sha);
        assertEquals(1, Live.count(Live.takeIn(A, sender.file(old.sha)), "here"));
        InAtak.waitFor("it is shown again", 10, () -> !Live.shows(Live.has(InAtak.texts(R.string.photo_not_here))));
    }

    @Test public void onlyPhotosNothingNeedsAreUnneeded() throws Exception {
        Photo kept = here(A, 0xff505050, 400), drafted = here("draft", 0xff606060, 400);
        onCard(A, kept);
        inDraft(B, drafted);
        // Left over, as after a run that could not read every card.
        Live.photosKnown(false);
        Photo loose = here("loose", 0xff707070, 0);
        Live.releasePhotos("loose");
        assertTrue(Live.keepsPhoto(loose.sha));
        AttachmentStore sender = new AttachmentStore(new File(dir, "sender"), Collections::emptySet, () -> 800_000_000);
        Photo waits = sender.add("X", picture(0xff808080), 1);
        assertEquals(1, Live.count(Live.takeIn(Live.PREFIX + "RM-NOT-HERE", sender.file(waits.sha)), "waiting"));

        MessagesTest.settings();
        Live.tap(R.string.photos_remove_unneeded);
        Live.said(R.string.photos_not_known);
        Live.tap(R.string.photos_remove_old);
        Live.said(R.string.photos_not_known);
        assertTrue(Live.keepsPhoto(loose.sha));

        Live.photosKnown(true);
        Live.tap(R.string.photos_remove_unneeded);
        asks("2 photos, 1 MB", "2 張照片，1 MB");
        assertTrue(Live.message(), Live.message().contains("1 of them came from another device") || Live.message().contains("其中 1 張來自其他裝置"));
        Live.tap(R.string.remove);
        Live.said("Removed from this device: 2 photos,", "已從此裝置移除：2 張照片");
        assertFalse(Live.keepsPhoto(loose.sha));
        assertEquals(Collections.emptyList(), Live.inPhotoFolder("incoming"));
        assertTrue(Live.hasPhoto(kept.sha));
        assertTrue(Live.hasPhoto(drafted.sha));
        Live.tap(R.string.photos_remove_unneeded);
        Live.said(R.string.photos_none_unneeded);
    }

    @Test public void allPhotosGoWithThoseOfDraftsAndEverythingStillWorks() throws Exception {
        Photo saved = here(A, 0xff909090, 0), drafted = here("draft", 0xffa0a0a0, 0);
        onCard(A, saved);
        inDraft(B, drafted);
        // One being made for a form that is still to get it, and a package on its way out.
        Photo making = here("making", 0xffb0b0b0, 0);
        File sending = Live.packedPhotos("test-removal.zip");
        try {
            List<String> cards = Live.storedHashes();
            MessagesTest.settings();
            Live.tap(R.string.photos_remove_all);
            asks("2 photos, 1 MB", "2 張照片，1 MB");
            assertTrue(Live.message(), Live.message().contains("1 draft has photos") || Live.message().contains("有 1 份暫存"));
            Live.tap(R.string.cancel);
            assertTrue(Live.keepsPhoto(saved.sha));
            Live.tap(R.string.photos_remove_all);
            Live.tap(R.string.remove);
            Live.said("Removed from this device: 2 photos,", "已從此裝置移除：2 張照片");
            assertFalse(Live.keepsPhoto(saved.sha));
            assertFalse(Live.hasPhoto(drafted.sha));
            assertTrue("not the one being made", Live.hasPhoto(making.sha));
            assertTrue("what is being sent goes on", sending.exists());
            assertEquals(cards, Live.storedHashes());
        } finally { assertTrue(sending.delete()); }
        Live.releasePhotos("making");
        assertFalse(Live.keepsPhoto(making.sha));
        Live.tap(R.string.photos_remove_all);
        Live.said(R.string.photos_none);

        // Asked to send one just as it went.
        Live.sendPhotos(A, Collections.singletonList(saved.sha), "TEST-NOBODY");
        said(R.string.photo_send_failed, "TEST");

        // The draft can still be saved, and a card without its file edited.
        Live.openCard(B, ROSTER_B);
        Live.waitPart(R.string.draft_from);
        Live.tap(R.string.save_only);
        InAtak.waitFor("saved", 10, () -> Live.casualty(B).photos.size() == 1 && Live.draft(B) == null);
        Live.openCard(A, ROSTER_A);
        Live.type(R.string.hint_unit, "NEW-UNIT");
        Live.tap(R.string.save_only);
        InAtak.waitFor("saved", 10, () -> Live.casualty(A).unit.equals("NEW-UNIT"));
        assertEquals(saved.sha, Live.casualty(A).photos.get(0).sha);

        List<String> cards = Live.storedHashes();
        Live.closePane();
        Live.restart();
        assertEquals("a start does not mind", cards, Live.storedHashes());
        assertEquals(saved.sha, Live.casualty(A).photos.get(0).sha);
    }
}
