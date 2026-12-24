package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.graphics.Bitmap;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.vipersq.casualtykit.core.Photo;
import io.github.vipersq.casualtykit.core.crdt.Card;

/**
 * Work goes on while many photos are deleted, and stops in the middle of it are made good. The files
 * are made up, and enough of them for a few seconds.
 */
@RunWith(InPlugin.class)
public class PhotoDeletionTest {
    private static final String KEEP = Live.PREFIX + "KEEP", BULK = Live.PREFIX + "BULK-", ROSTER = "TSTKEEP";
    private static final int PHOTOS = 400;
    private File dir;
    private Map<String, List<String>> cards;

    @Before public void begin() throws Exception {
        Live.begin();
        Live.keepsPhoto(String.format("%064x", 0));
        assumeTrue("there are photos on this device that are not of a test", here().isEmpty());
        dir = InAtak.emptyFolder("photo-deletion");
        Live.newCard(KEEP, ROSTER, null);
        cards = Live.bulk(BULK, PHOTOS, 10, 2000);
        assertEquals(PHOTOS, here().size());
    }

    @After public void end() throws Exception {
        if (dir == null) return;
        Live.end();
        InAtak.delete(dir);
        // Of aSecondFullRemovalKeepsItsMark, should it fail: nothing else would delete them.
        File more = new File(Live.photoFolder("").getParentFile(), "test-more");
        if (more.exists()) InAtak.delete(more);
        for (String f : Live.inPhotoFolder("incoming")) if (f.startsWith("00000000")) InAtak.delete(Live.photoFolder("incoming/" + f));
        Live.photosTake(-1);
        done();
        assertEquals(new HashSet<String>(), here());
        assertEquals(0, Live.photosUsed());
    }

    private static Set<String> here() throws Exception {
        Set<String> out = new HashSet<>();
        for (String f : Live.inPhotoFolder("")) if (f.endsWith(".jpg")) out.add(f.substring(0, f.length() - 4));
        return out;
    }

    /** All that was asked for is done, and the space in use is that of the files here. */
    private static void done() throws Exception {
        Live.keepsPhoto(String.format("%064x", 0));
        long n = 0;
        for (String f : Live.inPhotoFolder("")) if (f.endsWith(".jpg")) n += Live.photoFolder(f).length();
        assertEquals(n, Live.photosUsed());
    }

    private static void underWay() throws Exception { assertTrue("deleting still: more photos are needed for this test", Live.deletingPhotos()); }

    /** The cards go from the database first. */
    private static void begun() throws Exception { InAtak.waitFor("the photos go", 10, Live::deletingPhotos); }

    private Photo add(String card, int colour) throws Exception {
        File f = new File(dir, "in.png");
        Bitmap b = Bitmap.createBitmap(90, 60, Bitmap.Config.ARGB_8888);
        b.eraseColor(colour);
        try (OutputStream os = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, os); }
        b.recycle();
        return Live.addPhoto(card, f);
    }

    @Test public void whatComesToACardMeanwhileStays() throws Exception {
        List<String> uids = new ArrayList<>(cards.keySet());
        List<Card> again = new ArrayList<>();
        for (int i = 0; i < 5; i++) again.add(Live.card(uids.get(i * 8)));
        Live.deletePrefix(BULK);
        begun();
        // Made here, and on its card before the form lets go of it.
        Photo made = add(KEEP, 0xff123456);
        underWay();
        Live.receive(Live.edited(Live.card(KEEP), "TEST-DEVICE-B", "MEDIC-B", c -> c.photos.add(made)));
        Live.releasePhotos(KEEP);
        // Another device still has some of the cards, and sends them.
        Set<String> held = new HashSet<>();
        for (Card c : again) {
            Live.receive(c);
            Set<String> now = here();
            for (String sha : cards.get(c.uid)) if (now.contains(sha)) held.add(sha);
        }
        underWay();
        assertFalse("some were still there", held.isEmpty());
        // What is gone is not counted, and the rest is.
        assertTrue(Live.photosUsed() < PHOTOS * 2000L);
        done();
        held.add(made.sha);
        assertEquals(held, here());
    }

    @Test public void theScreensAndTheDraftsGoOn() throws Exception {
        Live.openCard(KEEP, ROSTER);
        Live.type(R.string.hint_unit, "NEW-UNIT");
        Live.deletePrefix(BULK);
        begun();
        Live.tap(R.string.keep_draft_back);
        Live.waitText(InAtak.texts(R.string.add_at_map_centre));
        InAtak.waitFor("the draft is stored", 5, () -> !Live.storedDrafts().isEmpty());
        underWay();
        MessagesTest.settings();
        // Looking for more to remove is answered too.
        Live.tap(R.string.photos_remove_unneeded);
        InAtak.waitFor("an answer", 5, () -> !Live.message().isEmpty());
        underWay();
        Live.tap(R.string.cancel);
        done();
        assertTrue(here().isEmpty());
        assertEquals("NEW-UNIT", Live.draft(KEEP).casualty().unit);
    }

    @Test public void theNextStartGoesOnWithWhatNothingNeeds() throws Exception {
        String kept = new ArrayList<>(cards.keySet()).get(39);
        List<String> gone = new ArrayList<>(cards.keySet());
        gone.remove(kept);
        for (String uid : gone) Live.forget(uid);
        underWay();
        Live.restart();
        done();
        assertEquals(new HashSet<>(cards.get(kept)), here());
        assertEquals(10, Live.casualty(kept).photos.size());
    }

    /** Then the rest stays: the cards have them, and each photo is whole or gone. */
    @Test public void aRemovalOfAllThatIsStoppedLeavesWholePhotos() throws Exception {
        List<String> stored = Live.storedHashes();
        MessagesTest.settings();
        Live.tap(R.string.photos_remove_all);
        Live.tap(R.string.remove);
        InAtak.waitFor("it began", 10, () -> here().size() < PHOTOS);
        underWay();
        Live.restart();
        done();
        int left = here().size();
        assertTrue("stopped in between: " + left, left > 0 && left < PHOTOS);
        for (String sha : here()) assertEquals(2000, Live.photoFolder(sha + ".jpg").length());
        assertEquals(stored, Live.storedHashes());
        MessagesTest.settings();
        Live.tap(R.string.photos_remove_all);
        Live.tap(R.string.remove);
        InAtak.waitFor("all gone", 30, () -> here().isEmpty());
        done();
    }

    /** The end of the first must not take the mark of the second, which has more to delete. */
    @Test public void aSecondFullRemovalKeepsItsMark() throws Exception {
        for (String row : Live.storedHashes()) assumeTrue("there are cards on this device that are not of a test", row.startsWith(Live.PREFIX));
        Live.closePane();
        File folder = Live.photoFolder("").getParentFile(), cards = new File(folder, "wipe_pending"), files = new File(folder, "wipe_files_pending");
        // Files that come in between: moved within the same storage, as that is quick.
        File more = new File(folder, "test-more");
        assertTrue(more.mkdirs());
        for (int i = 0; i < 80; i++) try (OutputStream os = new FileOutputStream(new File(more, String.format("%064x.jpg", i)))) { os.write(new byte[2000]); }
        Live.removeEverything();
        begun();
        // They are deleted after the photos of the cards, so the second goes on for a while.
        assertTrue(Live.photoFolder("incoming").isDirectory() || Live.photoFolder("incoming").mkdirs());
        for (File f : more.listFiles()) assertTrue(f.renameTo(Live.photoFolder("incoming/" + f.getName())));
        InAtak.delete(more);
        Live.photosTake(-1);
        underWay();
        Live.removeEverything();
        int seen = 0;
        while (Live.deletingPhotos()) {
            boolean marked = cards.exists() || files.exists();
            if (!Live.deletingPhotos()) break;
            assertTrue("a stop now would not be made good", marked);
            seen++;
            Thread.sleep(20);
        }
        assertTrue("it was looked at: " + seen, seen > 10);
        done();
        assertTrue(here().isEmpty());
        assertTrue(Live.inPhotoFolder("incoming").isEmpty());
        assertFalse(files.exists());
        Live.restart();
    }

    @Test public void aFullRemovalIsFinishedByTheNextStart() throws Exception {
        for (String row : Live.storedHashes()) assumeTrue("there are cards on this device that are not of a test", row.startsWith(Live.PREFIX));
        Live.closePane();
        Live.removeEverything();
        // Saved at once, not when the last photo is gone.
        long t = android.os.SystemClock.uptimeMillis();
        Photo made = add(KEEP, 0xff654321);
        Live.newCard(KEEP, ROSTER, c -> c.photos.add(made));
        Live.releasePhotos(KEEP);
        assertTrue("held up " + (android.os.SystemClock.uptimeMillis() - t) + " ms", android.os.SystemClock.uptimeMillis() - t < 2500);
        underWay();
        File folder = Live.photoFolder("").getParentFile();
        assertTrue(new File(folder, "wipe_files_pending").exists());
        assertFalse(new File(folder, "wipe_pending").exists());
        Live.restart();
        done();
        InAtak.waitFor("no more to finish", 10, () -> !new File(folder, "wipe_files_pending").exists());
        assertEquals("the card saved since, with its photo", java.util.Collections.singleton(made.sha), here());
        assertEquals(1, Live.storedHashes().size());
        assertEquals(made.sha, Live.casualty(KEEP).photos.get(0).sha);
    }
}
