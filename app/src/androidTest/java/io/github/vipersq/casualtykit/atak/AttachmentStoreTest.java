package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.ExifInterface;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import io.github.vipersq.casualtykit.core.Photo;

/** The photo files, in a folder of the test: what a picture is made into, and which files go when. */
@RunWith(InPlugin.class)
public class AttachmentStoreTest {
    private static final int RED = 0xffd02020, GREEN = 0xff20a020, BLUE = 0xff2020d0, YELLOW = 0xffd0d020;
    private File root, dir;
    private final Set<String> needed = new HashSet<>();
    private AttachmentStore store;

    @BeforeClass public static void atak() throws Exception { InAtak.start(); }

    @Before public void folder() {
        root = InAtak.emptyFolder("photos");
        dir = new File(root, "attachments");
        store = new AttachmentStore(dir, () -> needed);
    }

    @After public void clean() { InAtak.delete(root); }

    // ------------------------------------------------------------------ the picture

    /** Upright: red and green above, blue and yellow below. */
    private static int upright(int x, int y, int w, int h) { return y < h / 2 ? x < w / 2 ? RED : GREEN : x < w / 2 ? BLUE : YELLOW; }

    /** The picture as a camera held each way stores it, by what EXIF says row 0 and column 0 are. */
    private File turned(int orientation, int w, int h) throws Exception {
        boolean swap = orientation >= 5;
        int sw = swap ? h : w, sh = swap ? w : h;
        int[] px = new int[sw * sh];
        for (int y = 0; y < sh; y++) for (int x = 0; x < sw; x++) {
            int ux, uy;
            switch (orientation) {
                case 2: ux = w - 1 - x; uy = y; break;
                case 3: ux = w - 1 - x; uy = h - 1 - y; break;
                case 4: ux = x; uy = h - 1 - y; break;
                case 5: ux = y; uy = x; break;
                case 6: ux = w - 1 - y; uy = x; break;
                case 7: ux = w - 1 - y; uy = h - 1 - x; break;
                case 8: ux = y; uy = h - 1 - x; break;
                default: ux = x; uy = y;
            }
            px[y * sw + x] = upright(ux, uy, w, h);
        }
        File f = picture(Bitmap.createBitmap(px, sw, sh, Bitmap.Config.ARGB_8888), Bitmap.CompressFormat.JPEG);
        ExifInterface e = new ExifInterface(f.getPath());
        e.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(orientation));
        e.setAttribute(ExifInterface.TAG_MAKE, "TESTMAKE");
        e.setAttribute(ExifInterface.TAG_DATETIME, "2026:01:02 03:04:05");
        e.setAttribute(ExifInterface.TAG_GPS_LATITUDE, "1/1,2/1,3/1");
        e.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N");
        e.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "4/1,5/1,6/1");
        e.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E");
        e.saveAttributes();
        assertTrue("the picture given has a place", new ExifInterface(f.getPath()).getLatLong(new float[2]));
        return f;
    }

    private File picture(Bitmap b, Bitmap.CompressFormat format) throws Exception {
        File f = File.createTempFile("pic", null, root);
        try (OutputStream os = new FileOutputStream(f)) { b.compress(format, 95, os); }
        b.recycle();
        return f;
    }

    private static void assertUpright(String what, byte[] jpeg, int w, int h) {
        Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        assertEquals(what, w + "x" + h, b.getWidth() + "x" + b.getHeight());
        for (int[] at : new int[][] { { 1, 1 }, { 3, 1 }, { 1, 3 }, { 3, 3 } }) {
            int x = w * at[0] / 4, y = h * at[1] / 4;
            near(what + " at " + at[0] + "," + at[1], upright(x, y, w, h), b.getPixel(x, y));
        }
        b.recycle();
    }

    private static void near(String what, int want, int is) {
        int off = Math.abs(Color.red(want) - Color.red(is)) + Math.abs(Color.green(want) - Color.green(is)) + Math.abs(Color.blue(want) - Color.blue(is));
        assertTrue(what + ": wanted " + Integer.toHexString(want) + ", is " + Integer.toHexString(is), off < 40);
    }

    /** Only the picture itself: no EXIF or XMP (APP1) and no other application data but a colour profile. */
    private static void assertBare(byte[] jpeg) {
        int at = 2;
        while ((jpeg[at + 1] & 0xff) != 0xda) {
            int marker = jpeg[at + 1] & 0xff, len = (jpeg[at + 2] & 0xff) << 8 | jpeg[at + 3] & 0xff;
            String head = new String(jpeg, at + 4, Math.min(12, len - 2), StandardCharsets.ISO_8859_1);
            if (marker >= 0xe0 && marker <= 0xef || marker == 0xfe)
                assertTrue("segment " + Integer.toHexString(marker) + " " + head, marker == 0xe0 && head.startsWith("JFIF") || marker == 0xe2 && head.startsWith("ICC_PROFILE"));
            at += 2 + len;
        }
        String all = new String(jpeg, StandardCharsets.ISO_8859_1);
        for (String no : new String[] { "Exif", "TESTMAKE", "2026:01:02", "http://ns.adobe.com" }) assertFalse(no, all.contains(no));
    }

    @Test public void everyWayACameraIsHeldComesOutUprightAndBare() throws Exception {
        for (boolean decoder : new boolean[] { true, false })
            for (int o = 1; o <= 8; o++) {
                AttachmentStore.Made m = AttachmentStore.shrink(turned(o, 400, 300), decoder);
                assertUpright("orientation " + o + (decoder ? "" : " as before Android 9"), m.jpeg, 400, 300);
                assertBare(m.jpeg);
            }
    }

    @Test public void aLargePictureIsMadeSmall() throws Exception {
        for (boolean decoder : new boolean[] { true, false }) {
            AttachmentStore.Made m = AttachmentStore.shrink(turned(6, 4000, 3000), decoder);
            assertEquals("1600x1200", m.width + "x" + m.height);
            assertUpright("12 MP, turned", m.jpeg, 1600, 1200);
            assertUpright("long edge upright", AttachmentStore.shrink(turned(8, 1500, 2000), decoder).jpeg, 1200, 1600);
        }
        assertArrayEquals("never made larger", new int[] { 1600, 900 }, AttachmentStore.fit(1600, 900));
        assertArrayEquals("a thin one keeps a pixel", new int[] { 1600, 1 }, AttachmentStore.fit(20000, 3));
    }

    @Test public void seeThroughTurnsWhite() throws Exception {
        File png = picture(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888), Bitmap.CompressFormat.PNG);
        for (boolean decoder : new boolean[] { true, false }) {
            byte[] jpeg = AttachmentStore.shrink(png, decoder).jpeg;
            Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
            near("see-through", Color.WHITE, b.getPixel(32, 32));
        }
    }

    // ------------------------------------------------------------------ the files

    private Photo add(String card, int colour) throws Exception {
        Bitmap b = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888);
        b.eraseColor(colour);
        return store.add(card, picture(b, Bitmap.CompressFormat.PNG), 1234);
    }

    private Set<String> names(File d) {
        String[] list = d.list();
        return list == null ? new HashSet<String>() : new HashSet<>(Arrays.asList(list));
    }

    private Set<String> photos() {
        Set<String> out = new HashSet<>();
        for (String n : names(dir)) if (n.endsWith(".jpg")) out.add(n.substring(0, n.length() - 4));
        return out;
    }

    private static Set<String> set(String... of) { return new HashSet<>(Arrays.asList(of)); }

    @Test public void aPhotoIsOneFileNamedByItsHash() throws Exception {
        Photo p = add("CARD-A", RED);
        byte[] file = Files.readAllBytes(store.file(p.sha).toPath());
        StringBuilder hex = new StringBuilder();
        for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(file)) hex.append(String.format("%02x", b));
        assertEquals(hex.toString(), p.sha);
        assertEquals(file.length, p.size);
        assertEquals("80x60 at 1234", p.width + "x" + p.height + " at " + p.time);
        assertEquals(p.sha, add("CARD-B", RED).sha);
        assertEquals(set(p.sha + ".jpg", ".nomedia", "tmp"), names(dir));
        assertTrue("nothing left half done", names(new File(dir, "tmp")).isEmpty());
    }

    @Test public void whatIsNoPictureIsRefusedAndLeavesNothing() throws Exception {
        File text = new File(root, "text");
        Files.write(text.toPath(), "no picture".getBytes(StandardCharsets.UTF_8));
        File half = new File(root, "half");
        Files.write(half.toPath(), Arrays.copyOf(Files.readAllBytes(turned(1, 400, 300).toPath()), 300));
        for (File f : new File[] { text, half, new File(root, "missing") })
            try {
                store.add("CARD-A", f, 1);
                fail("taken for a picture: " + f.getName());
            } catch (AttachmentStore.Refused e) {
                assertEquals(AttachmentStore.Refused.Why.UNREADABLE, e.why);
            }
        assertTrue(photos().isEmpty());
        assertTrue(store.release("CARD-A").isEmpty());
    }

    @Test public void aFileGoesOnlyWhenNothingNeedsIt() throws Exception {
        String sha = add("CARD-A", RED).sha;
        add("CARD-B", RED);
        Set<String> one = Collections.singleton(sha);
        assertEquals("two open forms", 0, store.deleteUnheld(one));
        assertEquals(one, store.release("CARD-A"));
        assertEquals("one open form", 0, store.deleteUnheld(one));
        needed.add(sha);
        store.release("CARD-B");
        assertEquals("on a card", 0, store.deleteUnheld(one));
        assertEquals(one, photos());
        needed.clear();
        assertEquals(1, store.deleteUnheld(one));
        assertTrue(photos().isEmpty());
        assertEquals("gone already", 0, store.deleteUnheld(one));
    }

    @Test public void theSweepKeepsWhatIsNeededAndWhatIsNotOurs() throws Exception {
        String card = add("X", RED).sha, form = add("OPEN", GREEN).sha, none = add("X", BLUE).sha;
        store.release("X");
        needed.add(card);
        Files.write(new File(dir, "notes.txt").toPath(), new byte[1]);
        assertEquals(1, store.sweep());
        assertEquals(set(card, form), photos());
        assertFalse(store.has(none));
        assertTrue(names(dir).contains("notes.txt"));
    }

    @Test public void whatAnEarlierRunLeftIsTidiedUp() throws Exception {
        add("X", RED);
        long now = System.currentTimeMillis();
        File incoming = new File(dir, "incoming");
        assertTrue(incoming.mkdirs());
        at(new File(dir, "tmp/old.in"), now - 5000);
        at(new File(dir, "tmp/new.in"), now + 5000);
        at(new File(incoming, "late"), now - AttachmentStore.INCOMING_MS - 5000);
        at(new File(incoming, "waits"), now - AttachmentStore.INCOMING_MS + 60000);
        store.tidy(now);
        assertEquals(set("new.in"), names(new File(dir, "tmp")));
        assertEquals(set("waits"), names(incoming));
        assertEquals(1, photos().size());
    }

    private static void at(File f, long time) throws Exception {
        if (!f.exists()) Files.write(f.toPath(), new byte[1]);
        assertTrue(f.setLastModified(time));
    }

    @Test public void aFullRemovalTakesAllButWhatCameAfterIt() throws Exception {
        String before = add("X", RED).sha, after = add("X", GREEN).sha;
        store.releaseAll();
        long wipe = System.currentTimeMillis();
        needed.add(after);
        store.wipe(wipe, true);
        assertEquals("saved after it began", set(after), photos());

        // Stopped in between; the next start goes by time, as no card is loaded yet.
        needed.clear();
        before = add("X", RED).sha;
        store.releaseAll();
        at(store.file(before), wipe - 5000);
        at(store.file(after), wipe + 5000);
        at(new File(dir, "tmp/x.in"), wipe - 5000);
        store.wipe(wipe, false);
        assertEquals(set(after), photos());
        assertTrue(names(new File(dir, "tmp")).isEmpty());

        store.wipe(Long.MAX_VALUE, false);
        assertFalse("nothing left, not even the folder", dir.exists());
        add("X", RED);
        assertEquals("and it works again", 1, photos().size());
    }

    @Test public void aPhotoAddedWhileFilesAreCheckedIsNotLost() throws Exception {
        final String sha = add("X", RED).sha;
        store.release("X");
        final File in = new File(root, "again");
        Bitmap b = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888);
        b.eraseColor(RED);
        try (OutputStream os = new FileOutputStream(in)) { b.compress(Bitmap.CompressFormat.PNG, 95, os); }
        final boolean[] stop = { false };
        Thread check = new Thread(() -> { while (!stop[0]) { store.deleteUnheld(Collections.singleton(sha)); Thread.yield(); } });
        check.start();
        try {
            for (int i = 0; i < 100; i++) {
                assertEquals(sha, store.add("X", in, i).sha);
                assertTrue("round " + i, store.has(sha));
                store.release("X");
            }
        } finally { stop[0] = true; check.join(); }
    }
}
