package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Button;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import io.github.vipersq.casualtykit.core.Photo;

/**
 * How long the screen takes while many photos are deleted. A measurement, not a check: it is left
 * out unless asked for with {@code -Pandroid.testInstrumentationRunnerArguments.photos=852}, and
 * writes its times to logcat. Only on a device without cards, as one of its steps removes everything.
 */
@RunWith(InPlugin.class)
public class PhotoDeletionTimes {
    private static final String TAG = "PhotoDeletionTimes", KEEP = Live.PREFIX + "KEEP", BULK = Live.PREFIX + "BULK-", ROSTER = "TSTKEEP";
    private static final int EACH = Photo.MAX_PER_CARD, SIZE = 300_000;
    private int photos, limit;
    private File dir;
    private final Random random = new Random(1);

    interface Step { void run() throws Exception; }

    /** The longest time the UI thread did not get to a message, while it is watched. */
    private static final class Watch implements Runnable {
        final Handler ui = new Handler(Looper.getMainLooper());
        volatile long last, longest;
        volatile boolean on = true;
        Watch() { last = SystemClock.uptimeMillis(); ui.post(this); }
        @Override public void run() {
            long now = SystemClock.uptimeMillis();
            longest = Math.max(longest, now - last);
            last = now;
            if (on) ui.postDelayed(this, 10);
        }
    }

    @Before public void begin() throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        photos = Integer.parseInt(args.getString("photos", "0"));
        assumeTrue("only when asked for", photos > 0);
        Live.begin();
        assertEquals("only without cards", new ArrayList<String>(), Live.storedHashes());
        limit = PhotoLimit.index();
        PhotoLimit.set(3);
        Live.reminder(true, true);
        dir = InAtak.emptyFolder("photo-times");
    }

    @After public void end() throws Exception {
        if (dir == null) return;
        Live.end();
        InAtak.delete(dir);
        PhotoLimit.set(limit);
        InAtak.waitFor("no photo is left", 300, () -> left() == 0);
    }

    /** Photo files here, but for those of the card that stays. */
    private int left() throws Exception {
        int n = 0;
        for (String f : Live.inPhotoFolder("")) if (f.endsWith(".jpg")) n++;
        return n;
    }

    private long gone() throws Exception {
        int keep = Live.card(KEEP) == null ? 0 : 3;
        long until = SystemClock.uptimeMillis() + 300_000;
        while (left() > keep + 1 && SystemClock.uptimeMillis() < until) Thread.sleep(100);
        return SystemClock.uptimeMillis();
    }

    private byte[] picture() {
        Bitmap b = Bitmap.createBitmap(200, 150, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xff000000 | random.nextInt(0x1000000));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
        b.recycle();
        return out.toByteArray();
    }

    private void cards() throws Exception { cards(photos); }

    private void cards(int many) throws Exception {
        if (Live.card(KEEP) == null) {
            List<Photo> three = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                File in = new File(dir, "in.png");
                try (OutputStream os = new FileOutputStream(in)) { os.write(picture()); }
                three.add(Live.addPhoto(KEEP, in));
            }
            Live.newCard(KEEP, ROSTER, c -> c.photos.addAll(three));
            Live.releasePhotos(KEEP);
        }
        Live.bulk(BULK, many, EACH, SIZE);
        assertEquals(many + 3, left());
    }

    /** Above this many photos all steps are timed in one deletion, as it goes on long enough. */
    private static final int TOGETHER = 3000;
    /** For {@link #TOGETHER}. */
    private final List<Object[]> later = new ArrayList<>();

    private void together() throws Exception {
        List<Long> alone = new ArrayList<>();
        for (Object[] s : later) {
            ((Step) s[1]).run();
            long t = SystemClock.uptimeMillis();
            ((Step) s[2]).run();
            alone.add(SystemClock.uptimeMillis() - t);
        }
        Live.closePane();
        Live.dropDraft(KEEP);
        ((Step) later.get(0)[1]).run();
        cards();
        Live.deletePrefix(BULK);
        long begin = SystemClock.uptimeMillis();
        for (int i = 0; i < later.size(); i++) {
            Object[] s = later.get(i);
            ((Step) s[1]).run();
            int before = left();
            Watch w = new Watch();
            long t = SystemClock.uptimeMillis();
            ((Step) s[2]).run();
            long took = SystemClock.uptimeMillis() - t;
            w.on = false;
            Log.i(TAG, s[0] + ": " + alone.get(i) + " ms alone, " + took + " ms during a deletion (" + before + " files left before, " + left() + " after); UI thread held up " + w.longest + " ms at most");
        }
        Log.i(TAG, "all of " + photos + " photos in " + (gone() - begin) + " ms");
    }

    /** {@code during} once without and once with a deletion under way; {@code ready} brings up the screen it starts on. */
    private void time(String what, Step ready, Step during) throws Exception {
        if (photos > TOGETHER) { later.add(new Object[] { what, ready, during }); return; }
        ready.run();
        long t = SystemClock.uptimeMillis();
        during.run();
        long alone = SystemClock.uptimeMillis() - t;
        ready.run();
        cards();
        ready.run();
        Live.deletePrefix(BULK);
        long begin = SystemClock.uptimeMillis();
        Thread.sleep(300);
        int before = left();
        Watch w = new Watch();
        t = SystemClock.uptimeMillis();
        during.run();
        long took = SystemClock.uptimeMillis() - t;
        int after = left();
        long all = gone() - begin;
        w.on = false;
        Thread.sleep(100);
        Log.i(TAG, what + ": " + alone + " ms alone, " + took + " ms during a deletion (" + before + " files left before, " + after + " after); UI thread held up "
                + w.longest + " ms at most; all of " + photos + " photos in " + all + " ms");
    }

    /** The button above a card is "Back", or "Close" beside the list. */
    private static void back() throws Exception {
        String[] back = InAtak.texts(R.string.back), close = InAtak.texts(R.string.close_detail);
        Live.tap(Button.class, Live.is(back[0], back[1], close[0], close[1]), "back");
    }

    @Test public void times() throws Exception {
        PhotoLimit.set(3);
        cards(Math.min(photos, 100));
        Live.deletePrefix(BULK);
        gone();
        Step card = () -> Live.openCard(KEEP, ROSTER), list = () -> { Live.closePane(); Live.open(""); Live.tapRow(ROSTER); back(); };
        String[] add = InAtak.texts(R.string.add_at_map_centre);
        time("back to the list", card, () -> { back(); Live.waitText(add); });
        time("open a card with photos", list, () -> { Live.tapRow(ROSTER); Live.waitText(InAtak.texts(R.string.tccc_card, ROSTER)); InAtak.waitFor("its photos", 300, () -> Live.photoImages() == 3); });
        time("open Settings", list, MessagesTest::settings);
        List<android.app.Instrumentation.ActivityMonitor> none = Live.noCamera();
        try {
            time("add a photo", () -> { Live.closePane(); Live.dropDraft(KEEP); card.run(); }, () -> {
                int was = Live.photoImages();
                Live.tap(R.string.photo_take);
                Live.cameraGives(picture());
                InAtak.waitFor("it is on the form", 300, () -> Live.photoImages() == was + 1);
            });
            time("add a photo, until its draft is stored", () -> { Live.closePane(); Live.dropDraft(KEEP); card.run(); }, () -> {
                Live.tap(R.string.photo_take);
                Live.cameraGives(picture());
                InAtak.waitFor("a draft", 300, () -> Live.draft(KEEP) != null);
                InAtak.waitFor("stored", 300, () -> !Live.storedDrafts().isEmpty());
            });
            if (photos > TOGETHER) together();
        } finally { for (android.app.Instrumentation.ActivityMonitor m : none) InAtak.instrumentation().removeMonitor(m); }
        Live.closePane();
        Live.dropDraft(KEEP);
        // Opened once more, so that the form lets go of the added photo.
        card.run();
        saveAfterEverythingWent();
    }

    /** A full removal, and right after it a new card is saved. */
    private void saveAfterEverythingWent() throws Exception {
        cards();
        String uid = Live.newForm();
        Live.type(R.string.hint_roster, Live.NEW_ROSTER);
        Live.type(R.string.hint_name, Live.NEW_NAME);
        Live.removeEverything();
        long begin = SystemClock.uptimeMillis();
        Thread.sleep(300);
        Watch w = new Watch();
        long t = SystemClock.uptimeMillis();
        Live.tap(R.string.save_only);
        InAtak.waitFor("saved", 300, () -> Live.card(uid) != null);
        long took = SystemClock.uptimeMillis() - t;
        long all = gone() - begin;
        w.on = false;
        Log.i(TAG, "save a card after a full removal: " + took + " ms; UI thread held up " + w.longest + " ms at most; all in " + all + " ms");
        Live.closePane();
        Live.forget(uid);
        Live.restart();
    }
}
