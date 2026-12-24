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
    private long limit = 800_000_000;

    @BeforeClass public static void atak() throws Exception { InAtak.start(); }

    @Before public void folder() {
        root = InAtak.emptyFolder("photos");
        dir = new File(root, "attachments");
        store = new AttachmentStore(dir, () -> needed, () -> limit);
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

    private static byte[] jpeg(Bitmap b, int quality) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        assertTrue(b.compress(Bitmap.CompressFormat.JPEG, quality, out));
        return out.toByteArray();
    }

    /** Every pixel {@code grain} off grey at most: the more, the larger the file. */
    private static Bitmap noise(int w, int h, int grain) {
        java.util.Random r = new java.util.Random(7);
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) px[i] = Color.rgb(128 + r.nextInt(2 * grain + 1) - grain, 128 + r.nextInt(2 * grain + 1) - grain, 128 + r.nextInt(2 * grain + 1) - grain);
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    @Test public void aPhotoThatIsTooLargeIsWrittenAtALowerQuality() throws Exception {
        Set<Integer> used = new HashSet<>();
        // From a calm picture to one no camera makes.
        for (int grain : new int[] { 2, 10, 15, 20, 25, 30, 40, 127 }) {
            Bitmap b = noise(1600, 1600, grain);
            int quality = 80, size = jpeg(b, 80).length;
            for (int q : new int[] { 70, 60 }) if (size > AttachmentStore.AIM) size = jpeg(b, quality = q).length;
            File in = new File(root, "noise.png");
            try (OutputStream os = new FileOutputStream(in)) { b.compress(Bitmap.CompressFormat.PNG, 100, os); }
            b.recycle();
            AttachmentStore.Made m = AttachmentStore.shrink(in, true);
            assertTrue("grain " + grain + ": at " + quality + " " + size + ", is " + m.jpeg.length, Math.abs(size - m.jpeg.length) < 2000);
            assertTrue("other devices take it: " + m.jpeg.length, m.jpeg.length < AttachmentStore.MAX_RECEIVED);
            used.add(quality);
        }
        assertEquals("each quality was needed once", new HashSet<>(Arrays.asList(80, 70, 60)), used);
    }

    @Test public void aLargeReceivedPhotoIsNotShownLarger() {
        assertEquals("ours, on a tablet", 1, PhotoImages.sample(1600, 2560));
        assertEquals("as a tile", 8, PhotoImages.sample(1600, 200));
        assertEquals(2, PhotoImages.sample(AttachmentStore.MAX_RECEIVED_EDGE, 2560));
        assertEquals(4, PhotoImages.sample(8192, 4000));
    }

    // ------------------------------------------------------------------ how much there is

    /** What the store counted is what is there. */
    private void counted() {
        long n = 0;
        for (File d : new File[] { dir, new File(dir, "incoming") }) {
            File[] in = d.listFiles((x, name) -> name.endsWith(".jpg"));
            if (in != null) for (File f : in) n += f.length();
        }
        assertEquals(n, store.used());
    }

    private void refused(AttachmentStore.Refused.Why why, java.util.concurrent.Callable<?> what) throws Exception {
        Set<String> before = names(dir), waiting = names(new File(dir, "incoming"));
        try { what.call(); } catch (AttachmentStore.Refused e) {
            assertEquals(why, e.why);
            before.add("incoming");
            Set<String> now = names(dir);
            now.add("incoming");
            assertEquals("nothing came or went", before, now);
            assertEquals(waiting, names(new File(dir, "incoming")));
            assertEquals("nothing half done", Collections.emptySet(), names(new File(dir, "tmp")));
            counted();
            return;
        }
        fail("not refused");
    }

    /** A photo of another device, as ATAK unpacked it. */
    private File theirs(String name, Bitmap b) throws Exception {
        File f = new File(root, name);
        Files.write(f.toPath(), jpeg(b, 80));
        b.recycle();
        return f;
    }

    @Test public void overTheLimitNothingIsTakenAndNothingGoes() throws Exception {
        String one = add("A", RED).sha;
        counted();
        File other = theirs("other.jpg", noise(80, 60, 50)), wanted = theirs("wanted.jpg", noise(60, 80, 50));
        String sha = AttachmentStore.check(wanted);
        needed.add(sha);
        limit = store.used() + 10;
        assertTrue(store.full());
        refused(AttachmentStore.Refused.Why.FULL, () -> add("A", GREEN));
        refused(AttachmentStore.Refused.Why.FULL, () -> store.takeIn(sha, wanted));
        refused(AttachmentStore.Refused.Why.FULL, () -> store.takeIn(AttachmentStore.check(other), other));
        assertTrue("left for the caller", wanted.exists() && other.exists());

        // Less than there is: what is here stays, also at a start.
        limit = 1;
        assertEquals("one that is here takes no more room", one, add("B", RED).sha);
        store.tidy(System.currentTimeMillis());
        assertEquals(0, all(store.sweep()).shas.size());
        assertEquals(set(one), photos());
        refused(AttachmentStore.Refused.Why.FULL, () -> add("A", GREEN));

        limit = 800_000_000;
        assertFalse(store.full());
        assertTrue(store.takeIn(sha, wanted));
        counted();
    }

    @Test public void theCountFollowsWhatComesAndGoes() throws Exception {
        String red = add("A", RED).sha;
        add("A", RED);
        add("A", GREEN);
        counted();
        File f = theirs("f.jpg", noise(80, 60, 50)), g = theirs("g.jpg", noise(80, 60, 60));
        String waits = AttachmentStore.check(f), late = AttachmentStore.check(g);
        assertFalse(store.takeIn(waits, f));
        assertFalse(store.takeIn(waits, f));
        assertFalse(store.takeIn(late, g));
        counted();
        needed.add(waits);
        assertEquals(1, store.adopt(null));
        counted();
        at(new File(dir, "incoming/" + late + ".jpg"), System.currentTimeMillis() - AttachmentStore.INCOMING_MS - 60_000);
        assertEquals(1, store.expire(System.currentTimeMillis()));
        counted();
        store.release("A");
        assertEquals(1, all(store.unheld(Collections.singleton(red))).shas.size());
        counted();
        assertEquals(1, all(store.sweep()).shas.size());
        counted();
        AttachmentStore next = new AttachmentStore(dir, () -> needed, () -> limit);
        next.tidy(System.currentTimeMillis());
        assertEquals("counted at a start", store.used(), next.used());
        all(store.wipe(System.currentTimeMillis() + 5000, Collections.<File>emptyList()));
        counted();
        needed.clear();
        all(store.wipe(Long.MAX_VALUE, Collections.<File>emptyList()));
        assertEquals(0, store.used());
    }

    @Test public void onlySoMuchWaitsForACard() throws Exception {
        File in = new File(dir, "incoming"), f = theirs("f.jpg", noise(80, 60, 50));
        String sha = AttachmentStore.check(f);
        store.newTemp();
        assertTrue(in.mkdirs());
        // Takes no room on the disk, as nothing is written to it.
        try (java.io.RandomAccessFile big = new java.io.RandomAccessFile(new File(in, sha.replaceAll(".", "a") + ".jpg"), "rw")) { big.setLength(AttachmentStore.MAX_WAITING_BYTES - 10); }
        store.tidy(System.currentTimeMillis());
        refused(AttachmentStore.Refused.Why.WAITING, () -> store.takeIn(sha, f));
        needed.add(sha);
        assertTrue("its card is here", store.takeIn(sha, f));
        counted();
        InAtak.delete(in);
        assertTrue(in.mkdirs());
        store = new AttachmentStore(dir, () -> needed, () -> limit);
        needed.clear();
        InAtak.delete(store.file(sha));
        for (int i = 0; i < AttachmentStore.MAX_WAITING; i++) at(new File(in, String.format("%064x.jpg", i)), System.currentTimeMillis());
        store.tidy(System.currentTimeMillis());
        refused(AttachmentStore.Refused.Why.WAITING, () -> store.takeIn(sha, f));
    }

    @Test public void aReceivedPhotoLargerThanTheyAreMadeIsNotTaken() throws Exception {
        int most = AttachmentStore.MAX_RECEIVED_EDGE;
        assertTrue(AttachmentStore.check(theirs("long.jpg", Bitmap.createBitmap(most, 20, Bitmap.Config.ARGB_8888))) != null);
        assertEquals(null, AttachmentStore.check(theirs("longer.jpg", Bitmap.createBitmap(most + 1, 20, Bitmap.Config.ARGB_8888))));
        assertEquals(null, AttachmentStore.check(theirs("higher.jpg", Bitmap.createBitmap(20, most + 1, Bitmap.Config.ARGB_8888))));
        File heavy = theirs("heavy.jpg", noise(80, 60, 50));
        byte[] data = Files.readAllBytes(heavy.toPath());
        Files.write(heavy.toPath(), Arrays.copyOf(data, (int) AttachmentStore.MAX_RECEIVED));
        assertTrue(AttachmentStore.check(heavy) != null);
        Files.write(heavy.toPath(), Arrays.copyOf(data, (int) AttachmentStore.MAX_RECEIVED + 1));
        assertEquals(null, AttachmentStore.check(heavy));
    }

    @Test public void withoutMemoryNothingIsLeftHalfDone() throws Exception {
        File f = theirs("f.jpg", noise(80, 60, 50));
        String sha = AttachmentStore.check(f), here = add("A", RED).sha;
        needed.add(sha);
        refused(AttachmentStore.Refused.Why.FAILED, () -> store.takeIn(sha, Live.noMemory(f, new File(dir, "tmp/" + sha + ".part"))));
        assertTrue("and then it works", store.takeIn(sha, f));
        try {
            store.pack("p.zip", "m", Live.noMemory(Arrays.asList(here, sha), new File(dir, "outgoing/p.zip")));
            fail("packed");
        } catch (OutOfMemoryError e) {
            assertEquals("made up", e.getMessage());
        }
        assertTrue(names(new File(dir, "outgoing")).isEmpty());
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

    /** Around the size of the pieces a file is read in, and an empty one. */
    @Test public void aCopyIsWholeAndHasTheHashOfTheFile() throws Exception {
        int piece = 64 * 1024;
        for (int size : new int[] { 0, 1, piece - 1, piece, piece + 1, 3 * piece + 7 }) {
            byte[] data = new byte[size];
            new java.util.Random(size).nextBytes(data);
            File f = new File(root, "data");
            Files.write(f.toPath(), data);
            StringBuilder hex = new StringBuilder();
            for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(data)) hex.append(String.format("%02x", b));
            java.io.ByteArrayOutputStream to = new java.io.ByteArrayOutputStream();
            assertEquals(size + " bytes", hex.toString(), AttachmentStore.copy(f, to));
            assertArrayEquals(size + " bytes", data, to.toByteArray());
            assertEquals(size + " bytes, hash only", hex.toString(), AttachmentStore.copy(f, null));
        }
        try {
            AttachmentStore.copy(new File(root, "missing"), null);
            fail("a hash of a file that is not there");
        } catch (java.io.IOException expected) { }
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
        assertEquals("two open forms", 0, all(store.unheld(one)).shas.size());
        assertEquals(one, store.release("CARD-A"));
        assertEquals("one open form", 0, all(store.unheld(one)).shas.size());
        needed.add(sha);
        store.release("CARD-B");
        assertEquals("on a card", 0, all(store.unheld(one)).shas.size());
        assertEquals(one, photos());
        needed.clear();
        assertEquals(1, all(store.unheld(one)).shas.size());
        assertTrue(photos().isEmpty());
        assertEquals("gone already", 0, all(store.unheld(one)).shas.size());
    }

    @Test public void theSweepKeepsWhatIsNeededAndWhatIsNotOurs() throws Exception {
        String card = add("X", RED).sha, form = add("OPEN", GREEN).sha, none = add("X", BLUE).sha;
        store.release("X");
        needed.add(card);
        Files.write(new File(dir, "notes.txt").toPath(), new byte[1]);
        assertEquals(1, all(store.sweep()).shas.size());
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
        all(store.wipe(wipe, Collections.<File>emptyList()));
        assertEquals("saved after it began", set(after), photos());

        // Stopped in between: the next start knows its cards, and what came after it began is told by its time.
        before = add("X", RED).sha;
        store.releaseAll();
        at(new File(dir, "tmp/x.in"), wipe - 5000);
        at(new File(dir, "tmp/y.in"), wipe + 5000);
        File old = new File(root, "old.cot");
        at(old, wipe - 5000);
        all(store.wipe(wipe, Collections.singletonList(old)));
        assertEquals(set(after), photos());
        assertEquals(set("y.in"), names(new File(dir, "tmp")));
        assertFalse(old.exists());

        needed.clear();
        all(store.wipe(Long.MAX_VALUE, Collections.<File>emptyList()));
        assertTrue(photos().isEmpty());
        assertTrue(names(new File(dir, "tmp")).isEmpty());
        assertEquals(0, store.used());
        add("X", RED);
        assertEquals("and it works again", 1, photos().size());
    }

    @Test public void aRemovalTakesWhatItSaysAndNothingElse() throws Exception {
        String held = add("A", RED).sha, loose = add("B", GREEN).sha, form = add("C", BLUE).sha;
        store.release("A"); store.release("B");
        needed.add(held);
        // Another device's photo, whose card is not here.
        AttachmentStore other = new AttachmentStore(new File(root, "other"), () -> new HashSet<>(), () -> limit);
        String waits = other.add("X", picture(flat(YELLOW), Bitmap.CompressFormat.PNG), 1).sha;
        assertFalse(store.takeIn(waits, other.file(waits)));
        store.tidy(0);
        long all = store.used();

        AttachmentStore.Found f = store.find(AttachmentStore.Removal.UNNEEDED, new HashSet<>());
        assertEquals(set(loose, waits), f.shas);
        assertEquals(1, f.waiting);
        assertEquals(store.file(loose).length() + other.file(waits).length(), f.bytes);
        assertEquals("only looked", all, store.used());
        assertTrue(store.has(loose));

        // Not what was not asked about, nor what is needed since.
        assertEquals(set(loose), all(store.remove(AttachmentStore.Removal.UNNEEDED, new HashSet<>(), set(loose, held))).shas);
        assertFalse(store.has(loose));
        needed.add(waits);
        assertTrue(all(store.remove(AttachmentStore.Removal.UNNEEDED, new HashSet<>(), set(waits))).shas.isEmpty());

        // Old: only of those it is told, and not the one a form is still to get.
        assertEquals(set(held), store.find(AttachmentStore.Removal.OLD, set(held, form, waits)).shas);
        assertTrue(store.find(AttachmentStore.Removal.OLD, new HashSet<>()).shas.isEmpty());

        f = store.find(AttachmentStore.Removal.ALL, new HashSet<>());
        assertEquals(set(held, waits), f.shas);
        assertEquals(f.bytes, all(store.remove(AttachmentStore.Removal.ALL, new HashSet<>(), f.shas)).bytes);
        assertEquals(set(form), photos());
        assertEquals(store.file(form).length(), store.used());

        // A card still names them: no error at a start, and one that comes again is taken in.
        store.tidy(0);
        assertEquals(0, all(store.sweep()).shas.size());
        assertTrue(store.takeIn(waits, other.file(waits)));
        assertEquals(store.file(form).length() + store.file(waits).length(), store.used());
    }

    /** Deletes to the end. */
    private static AttachmentStore.Found all(AttachmentStore.Deletion d) {
        assertTrue(d.some(60_000));
        return d.gone;
    }

    /** Photos nothing holds. */
    private java.util.List<String> loose(int n) throws Exception {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) out.add(add("X", 0xff000000 | (i + 1) * 0x1a1a1a).sha);
        store.release("X");
        counted();
        return out;
    }

    /** One file for each call. */
    private void one(AttachmentStore.Deletion d) throws Exception {
        assertFalse(d.some(0));
        counted();
    }

    @Test public void whatIsNeededSinceADeletionBeganStays() throws Exception {
        java.util.List<String> p = loose(8);
        File theirs = new File(root, "theirs.jpg");
        Files.copy(store.file(p.get(4)).toPath(), theirs.toPath());
        AttachmentStore.Deletion d = store.unheld(p);
        assertTrue(store.deleting());
        one(d);
        assertFalse(store.has(p.get(0)));

        // A card names one, and a second one from a form that is closed once its card has it.
        needed.add(p.get(1));
        store.named(set(p.get(1)));
        assertEquals("the same picture again", p.get(2), add("FORM", 0xff000000 | 3 * 0x1a1a1a).sha);
        needed.add(p.get(2));
        store.named(set(p.get(2)));
        store.release("FORM");
        // One is on a form that stays open, and one comes from another device again, for a card that is not here.
        assertEquals(p.get(3), add("OPEN", 0xff000000 | 4 * 0x1a1a1a).sha);
        assertFalse(store.takeIn(p.get(4), theirs));
        assertEquals("waits like any other", set(p.get(4) + ".jpg"), names(new File(dir, "incoming")));
        counted();
        String fresh = add("OPEN", RED).sha;
        for (int i = 1; i < 7; i++) one(d);
        assertTrue(d.some(60_000));
        assertFalse(store.deleting());
        counted();
        assertEquals(set(p.get(1), p.get(2), p.get(3), fresh), photos());
        assertEquals(set(p.get(0), p.get(5), p.get(6), p.get(7)), d.gone.shas);
        needed.add(p.get(4));
        assertEquals("and gets its card", 1, store.adopt(null));

        // The one that takes all photos does not take what came to a card meanwhile either.
        d = store.remove(AttachmentStore.Removal.ALL, new HashSet<>(), new HashSet<>(Arrays.asList(p.get(1), p.get(2), p.get(4))));
        store.named(set(p.get(2)));
        assertEquals(set(p.get(1), p.get(4)), all(d).shas);
        assertTrue(store.has(p.get(2)));
        counted();
    }

    @Test public void aDeletionStoppedHalfWayIsFinishedByTheNextStart() throws Exception {
        java.util.List<String> p = loose(5);
        needed.add(p.get(4));
        AttachmentStore.Deletion d = store.unheld(p);
        one(d);
        one(d);
        d.end();
        assertFalse(store.deleting());
        store = new AttachmentStore(dir, () -> needed, () -> limit);
        store.tidy(System.currentTimeMillis());
        counted();
        assertEquals(2, all(store.sweep()).shas.size());
        assertEquals(set(p.get(4)), photos());
        counted();

        // And so is a full removal, but for what came since.
        needed.clear();
        loose(5);
        long wipe = System.currentTimeMillis() + 1000;
        d = store.wipe(wipe, Collections.<File>emptyList());
        one(d);
        d.end();
        store = new AttachmentStore(dir, () -> needed, () -> limit);
        store.tidy(System.currentTimeMillis());
        String after = add("OPEN", BLUE).sha;
        all(store.wipe(wipe, Collections.<File>emptyList()));
        assertEquals(set(after), photos());
        counted();
    }

    @Test public void theCameraCanStillWriteAfterAFullRemoval() throws Exception {
        loose(2);
        // The file is made by the camera app, later.
        File picture = store.newTemp();
        assertFalse(picture.exists());
        all(store.wipe(System.currentTimeMillis(), Collections.<File>emptyList()));
        assertTrue(photos().isEmpty());
        Files.write(picture.toPath(), new byte[1]);
        assertTrue(picture.exists());
    }

    /** What the screens ask of the store, while a file is being worked on for as long as it takes. */
    @Test public void theScreensDoNotWaitForAFile() throws Exception {
        String here = add("A", RED).sha;
        final File in = theirs("slow.jpg", noise(80, 60, 50));
        final String sha = AttachmentStore.check(in);
        final java.util.concurrent.CountDownLatch busy = new java.util.concurrent.CountDownLatch(1), go = new java.util.concurrent.CountDownLatch(1);
        final File slow = new File(in.getPath()) {
            @Override public String getPath() {
                if (new File(dir, "tmp/" + sha + ".part").exists()) {
                    busy.countDown();
                    try { go.await(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                }
                return super.getPath();
            }
        };
        java.util.concurrent.ExecutorService other = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<Boolean> taking = other.submit(() -> store.takeIn(sha, slow));
            assertTrue(busy.await(10, java.util.concurrent.TimeUnit.SECONDS));
            other.submit(() -> {
                store.named(set(here));
                store.deleting();
                store.used();
                store.full();
                store.newTemp();
                assertTrue(store.has(here));
                assertEquals(set(here), store.release("A"));
                store.releaseAll();
                return null;
            }).get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertFalse("it was held all the time", taking.isDone());
            go.countDown();
            assertFalse(taking.get(10, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            go.countDown();
            other.shutdown();
        }
    }

    private static Bitmap flat(int colour) {
        Bitmap b = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888);
        b.eraseColor(colour);
        return b;
    }

    @Test public void aPhotoAddedWhileFilesAreCheckedIsNotLost() throws Exception {
        final String sha = add("X", RED).sha;
        store.release("X");
        final File in = new File(root, "again");
        Bitmap b = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888);
        b.eraseColor(RED);
        try (OutputStream os = new FileOutputStream(in)) { b.compress(Bitmap.CompressFormat.PNG, 95, os); }
        final boolean[] stop = { false };
        Thread check = new Thread(() -> { while (!stop[0]) { all(store.unheld(Collections.singleton(sha))); Thread.yield(); } });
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
