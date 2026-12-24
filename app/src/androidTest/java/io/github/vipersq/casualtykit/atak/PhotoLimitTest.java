package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

import io.github.vipersq.casualtykit.core.Photo;

/** What Settings says when the limit on photos is set below what they take. How much they take is made up. */
@RunWith(InPlugin.class)
public class PhotoLimitTest {
    private static final String A = Live.PREFIX + "LIMIT-A";
    private int was;

    @Before public void begin() throws Exception {
        Live.begin();
        was = PhotoLimit.index();
    }

    @After public void end() throws Exception {
        PhotoLimit.set(was);
        Live.releasePhotos(A);
        Live.photosTake(-1);
        Live.end();
    }

    /** Settings with this limit and use, then another limit chosen there. */
    private static void choose(int from, long used, int to) throws Exception {
        PhotoLimit.set(from);
        Live.photosTake(used);
        MessagesTest.settings();
        Live.pick(R.string.photo_limit, R.array.photo_limit_entries, to);
        InAtak.waitFor("the choice is kept", 10, () -> PhotoLimit.index() == to);
    }

    private static void asked(String... inMessage) throws Exception {
        InAtak.waitFor("the message", 10, () -> !Live.message().isEmpty());
        for (String s : inMessage) assertTrue(Live.message(), Live.message().contains(s));
    }

    private static void notAsked() throws Exception {
        Thread.sleep(1000);
        assertEquals("", Live.message());
    }

    private static boolean saysFull() throws Exception { return Live.shows(Live.has(InAtak.texts(R.string.photo_limit_reached))); }

    @Test public void lessThanIsInUseSaysHowMuchIsOverAndKeepsTheChoice() throws Exception {
        choose(1, 450_200_000, 0);
        asked("451 MB", "400 MB", "51 MB");
        Live.tap(R.string.photo_over_keep);
        InAtak.waitFor("closed", 10, () -> Live.message().isEmpty());
        assertEquals("the choice stands", 0, PhotoLimit.index());
        assertEquals("nothing went", 450_200_000, Live.photosUsed());
        assertTrue(saysFull());
        // The same one again says nothing new.
        Live.pick(R.string.photo_limit, R.array.photo_limit_entries, 0);
        notAsked();
        // Nor does more, though it is still too little.
        Live.photosTake(900_000_000);
        Live.pick(R.string.photo_limit, R.array.photo_limit_entries, 1);
        InAtak.waitFor("the choice is kept", 10, () -> PhotoLimit.index() == 1);
        notAsked();
    }

    @Test public void lessThatIsStillEnoughSaysNothing() throws Exception {
        choose(3, 100_000_000, 0);
        notAsked();
        assertFalse(saysFull());
    }

    /** Full a little below the limit, as one more photo has to fit; over only above it. */
    @Test public void nearTheLimitTheMessageAndTheLineAgree() throws Exception {
        choose(1, 400_000_000, 0);
        notAsked();
        assertTrue(saysFull());
        choose(1, 400_000_001, 0);
        asked("401 MB", "1 MB");
        Live.tap(R.string.photo_over_keep);
        assertTrue(saysFull());
    }

    @Test public void theMessageLeadsToTheRemovalsAndRemovesNothingItself() throws Exception {
        File dir = InAtak.emptyFolder("photo-limit");
        Photo p;
        try {
            File in = new File(dir, "in.jpg");
            Bitmap b = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888);
            b.eraseColor(0xff405060);
            try (OutputStream os = new FileOutputStream(in)) { b.compress(Bitmap.CompressFormat.JPEG, 90, os); }
            p = Live.addPhoto(A, in);
        } finally { InAtak.delete(dir); }
        int[] ways = { R.string.photos_remove_unneeded, R.string.photos_remove_old, R.string.photos_remove_all };
        for (int way : ways) {
            choose(1, 450_000_000, 0);
            asked("50 MB");
            Live.tap(R.string.photo_over_remove);
            Live.pick(InAtak.texts(way));
            if (way == R.string.photos_remove_old) {
                String[] t = InAtak.texts(R.string.photos_older, 30, "");
                Live.waitFor(TextView.class, Live.has(t), t[0]);
                Live.tap(R.string.cancel);
            } else Live.said(way == R.string.photos_remove_all ? R.string.photos_none : R.string.photos_none_unneeded);
            // It is of a form that is open, which no removal takes.
            assertTrue(Live.hasPhoto(p.sha));
        }
    }

    /** Both pages of settings say it with this. */
    @Test public void theNumbersAddUp() throws Exception {
        Resources res = InAtak.pluginContext().getResources();
        assertNull("the same", PhotoLimit.over(res, 0, 0, 900_000_000));
        assertNull("more", PhotoLimit.over(res, 0, 1, 900_000_000));
        assertNull("enough", PhotoLimit.over(res, 3, 2, 1_600_000_000));
        String s = PhotoLimit.over(res, 3, 2, 1_610_000_000);
        assertTrue(s, s.contains("1,610 MB") && s.contains("1.6 GB") && s.contains(" 10 MB"));
        assertEquals(1, PhotoLimit.index("nonsense"));
        assertEquals(3, PhotoLimit.index("3200"));
    }
}
