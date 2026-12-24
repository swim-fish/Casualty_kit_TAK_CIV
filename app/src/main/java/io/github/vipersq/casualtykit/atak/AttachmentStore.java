package io.github.vipersq.casualtykit.atak;

import android.annotation.TargetApi;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.media.ExifInterface;
import android.os.Build;
import android.os.SystemClock;

import com.atakmap.coremap.io.IOProviderFactory;
import com.atakmap.coremap.log.Log;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import io.github.vipersq.casualtykit.core.Photo;

/**
 * The photo files of this device: {@code attachments/<sha>.jpg}, one for each photo however many
 * cards name it. A photo added here is made small and written anew, so nothing the camera put
 * beside the picture (place, time, device) is kept. See docs/plans/photo-attachments.md.
 *
 * <p>Who still needs a file is for {@link Repo} to say ({@link Holders}); an open form is noted
 * here. A file is added, and checked and deleted, under one lock, so a photo added again just as
 * its last holder goes is not lost.
 */
final class AttachmentStore {
    private static final String TAG = "CasualtyKit";
    static final int LONG_EDGE = 1600;
    /** A photo larger than {@link #AIM} is written again at the next of these; at the last it is taken as it is. */
    static final int[] QUALITIES = { 80, 70, 60 };
    static final int AIM = 500_000;
    /** Not below this much free space: ATAK and the card database need it more than a photo. */
    private static final long KEEP_FREE = 200_000_000;
    /** A received file no card has named by then is deleted. */
    static final long INCOMING_MS = 24L * 60 * 60 * 1000;
    /** Largest photo taken in from another device. Those made here are smaller, whatever is on them. */
    static final long MAX_RECEIVED = 2_000_000;
    /** Longest edge of one, in pixels: more than is made here, for later versions. */
    static final int MAX_RECEIVED_EDGE = 4096;
    /** Files that may wait in {@code incoming/}, and their size, so that packages nobody asked for do not fill the device. */
    static final int MAX_WAITING = 100;
    static final long MAX_WAITING_BYTES = 100_000_000;
    private static final String END = ".jpg";

    /** The photos cards and drafts need, by hash; asked when files are about to be deleted. */
    interface Holders { Set<String> held(); }

    /** How many bytes the photos may take ({@link PhotoLimit}). */
    interface Limit { long bytes(); }

    /** Why a photo was not added. Nothing was written. */
    static final class Refused extends IOException {
        /** {@code FULL}: the limit on photos is reached. {@code WAITING}: so is the one on photos without a card. */
        enum Why { UNREADABLE, NO_SPACE, FULL, WAITING, FAILED }
        final Why why;
        Refused(Why why, String what, Throwable cause) { super(what, cause); this.why = why; }
    }

    /** {@code incoming/}: received, for a card that is not here yet. {@code outgoing/}: packages being sent. */
    private final File dir, tmp, incoming, outgoing;
    private final Holders holders;
    private final Limit limit;
    /** Bytes of the photos here and in {@code incoming/}, kept up as they come and go; -1 until they were listed once. */
    private volatile long used = -1;
    /**
     * Held while photo files are added, moved or deleted, and for one file at a time where there can
     * be many. Fair, so that a photo being added gets its turn between two that are deleted. Never
     * taken on the UI thread.
     */
    private final ReentrantLock lock = new ReentrantLock(true);
    /** Photos added to a form that is still open, by card. Its lock is never held while a file is touched. */
    private final Map<String, Set<String>> forms = new HashMap<>();
    /** The deletions under way. Guarded by {@link #forms}. */
    private final Set<Deletion> deletions = new HashSet<>();

    AttachmentStore(File dir, Holders holders, Limit limit) {
        this.dir = dir;
        this.holders = holders;
        this.limit = limit;
        tmp = new File(dir, "tmp");
        incoming = new File(dir, "incoming");
        outgoing = new File(dir, "outgoing");
    }

    /** The name of a photo's file, here and in a package. */
    static String name(String sha) { return sha + END; }

    /** Where the file of a photo is or would be. */
    File file(String sha) {
        if (!Photo.isSha(sha)) throw new IllegalArgumentException("not a SHA-256: " + sha);
        return new File(dir, name(sha));
    }

    boolean has(String sha) { return IOProviderFactory.exists(file(sha)); }

    /** The JPEG of a photo that is here. */
    byte[] read(String sha) throws IOException {
        File f = file(sha);
        try (InputStream is = IOProviderFactory.getInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(512 * 1024);
            byte[] buf = new byte[64 * 1024];
            for (int n; (n = is.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    /** A name in {@code tmp/} for a picture on its way in. The caller deletes the file. */
    File newTemp() throws IOException {
        make();
        return new File(tmp, java.util.UUID.randomUUID() + ".in");
    }

    private void make(File... more) throws IOException {
        List<File> all = new ArrayList<>(Arrays.asList(dir, tmp));
        all.addAll(Arrays.asList(more));
        for (File d : all)
            if (!IOProviderFactory.exists(d) && !IOProviderFactory.mkdirs(d) && !IOProviderFactory.exists(d)) throw new IOException("could not make " + d);
        // Without it a media scan would list the photos in the gallery.
        File hide = new File(dir, ".nomedia");
        if (!hide.exists() && !hide.createNewFile() && !hide.exists()) throw new IOException("could not make " + hide);
    }

    // ------------------------------------------------------------------ how much there is

    /** Bytes the photos take. Known once {@link #tidy} ran, 0 before; lists nothing, so also for the UI thread. */
    long used() { return Math.max(0, used); }

    /** Whether there is no room left for a photo as large as they usually are. For the UI thread too. */
    boolean full() { return used() + AIM > limit.bytes(); }

    private long counted() {
        if (used < 0) {
            long n = 0;
            for (File d : new File[] { dir, incoming }) for (File f : files(d)) if (isPhoto(f)) n += IOProviderFactory.length(f);
            used = n;
        }
        return used;
    }

    /** Refuses {@code more} bytes that would go over the limit. Nothing is deleted to make room: every photo is on a card, or may be soon. */
    private void room(long more) throws Refused {
        if (more > 0 && counted() + more > limit.bytes()) throw new Refused(Refused.Why.FULL, "the limit on photos is reached", null);
        if (dir.getUsableSpace() < KEEP_FREE + more) throw new Refused(Refused.Why.NO_SPACE, "not enough free space for a photo", null);
    }

    // ------------------------------------------------------------------ adding

    /**
     * Makes a photo of the picture in {@code in} for the open form of {@code card}, which holds the
     * file until {@link #release}. Takes a good part of a second: not on the UI thread.
     */
    Photo add(String card, File in, long time) throws Refused {
        Made m;
        String sha;
        try {
            m = shrink(in);
            sha = hex(sha256().digest(m.jpeg));
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            throw new Refused(Refused.Why.UNREADABLE, "could not read the picture", e);
        }
        place(card, sha, m.jpeg);
        return new Photo(time, sha, m.jpeg.length, m.width, m.height, "");
    }

    /** Writes the file, which has its name only once it is whole, and notes it for the form. */
    private void place(String card, String sha, byte[] jpeg) throws Refused {
        lock.lock();
        try { placeNow(card, sha, jpeg); } finally { lock.unlock(); }
    }

    private void placeNow(String card, String sha, byte[] jpeg) throws Refused {
        File part = new File(tmp, sha + ".part"), f = file(sha);
        try {
            make();
            long more = IOProviderFactory.exists(f) ? 0 : jpeg.length;
            room(more);
            try (OutputStream os = IOProviderFactory.getOutputStream(part)) { os.write(jpeg); }
            // Also when it is there already: its time then says it was added after a wipe began.
            if (!IOProviderFactory.renameTo(part, f)) throw new IOException("could not move the photo into place");
            used = counted() + more;
        } catch (Refused e) {
            throw e;
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            if (IOProviderFactory.exists(part)) IOProviderFactory.delete(part);
            throw new Refused(Refused.Why.FAILED, "could not write the photo", e);
        }
        synchronized (forms) {
            Set<String> of = forms.get(card);
            if (of == null) forms.put(card, of = new HashSet<>());
            of.add(sha);
            named(Collections.singleton(sha));
        }
    }

    /** The form of {@code card} was saved or given up. Returns the photos only noted for it, to be checked. */
    Set<String> release(String card) {
        synchronized (forms) {
            Set<String> of = forms.remove(card);
            return of == null ? new HashSet<String>() : of;
        }
    }

    /** No form holds a photo any more: everything is being removed. */
    void releaseAll() { synchronized (forms) { forms.clear(); } }

    static final class Made {
        final byte[] jpeg; final int width, height;
        Made(byte[] jpeg, int width, int height) { this.jpeg = jpeg; this.width = width; this.height = height; }
    }

    private static Made shrink(File in) throws IOException { return shrink(in, Build.VERSION.SDK_INT >= 28); }

    /** The picture upright, at most {@link #LONG_EDGE} long, as a JPEG with nothing but the picture. */
    static Made shrink(File in, boolean decoder) throws IOException {
        Bitmap from = null, to = null;
        try {
            Matrix m = new Matrix();
            int w, h;
            if (decoder) {
                from = decode(in);
                w = from.getWidth(); h = from.getHeight();
            } else {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(in.getPath(), o);
                int edge = Math.max(o.outWidth, o.outHeight);
                if (edge <= 0) throw new IOException("not a picture");
                o = new BitmapFactory.Options();
                o.inSampleSize = 1;
                while (edge / (o.inSampleSize * 2) >= LONG_EDGE) o.inSampleSize *= 2;
                from = BitmapFactory.decodeFile(in.getPath(), o);
                if (from == null) throw new IOException("not a picture that can be read");
                boolean turned = upright(m, orientation(in), from.getWidth(), from.getHeight());
                int[] size = fit(turned ? from.getHeight() : from.getWidth(), turned ? from.getWidth() : from.getHeight());
                w = size[0]; h = size[1];
                m.postScale(w / (float) (turned ? from.getHeight() : from.getWidth()), h / (float) (turned ? from.getWidth() : from.getHeight()));
            }
            // Drawn anew: what is see-through turns white rather than black, and a second image some
            // phones keep inside the picture (Ultra HDR) does not come along.
            to = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(to);
            c.drawColor(Color.WHITE);
            c.drawBitmap(from, m, new Paint(Paint.FILTER_BITMAP_FLAG));
            ByteArrayOutputStream out = new ByteArrayOutputStream(512 * 1024);
            for (int quality : QUALITIES) {
                out.reset();
                if (!to.compress(Bitmap.CompressFormat.JPEG, quality, out)) throw new IOException("could not write a JPEG");
                if (out.size() <= AIM) break;
            }
            return new Made(out.toByteArray(), w, h);
        } finally {
            if (from != null) from.recycle();
            if (to != null) to.recycle();
        }
    }

    /** Decoded at the size wanted and upright: ImageDecoder knows how each format says it is turned. */
    @TargetApi(28)
    private static Bitmap decode(File in) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(in), (d, info, source) -> {
            int[] size = fit(info.getSize().getWidth(), info.getSize().getHeight());
            d.setTargetSize(size[0], size[1]);
            // A bitmap in graphics memory cannot be drawn on a canvas of our own.
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
        });
    }

    /** The size to make it: never larger than it was. */
    static int[] fit(int w, int h) {
        int edge = Math.max(w, h);
        if (edge <= LONG_EDGE) return new int[] { w, h };
        return new int[] { Math.max(1, Math.round(w * (float) LONG_EDGE / edge)), Math.max(1, Math.round(h * (float) LONG_EDGE / edge)) };
    }

    private static int orientation(File in) {
        try {
            return new ExifInterface(in.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException | RuntimeException e) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    /** Turns a picture of {@code w} by {@code h} as its EXIF says; true when that swaps width and height. */
    private static boolean upright(Matrix m, int orientation, int w, int h) {
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.setValues(new float[] { -1, 0, w, 0, 1, 0, 0, 0, 1 }); return false;
            case ExifInterface.ORIENTATION_ROTATE_180: m.setValues(new float[] { -1, 0, w, 0, -1, h, 0, 0, 1 }); return false;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: m.setValues(new float[] { 1, 0, 0, 0, -1, h, 0, 0, 1 }); return false;
            case ExifInterface.ORIENTATION_TRANSPOSE: m.setValues(new float[] { 0, 1, 0, 1, 0, 0, 0, 0, 1 }); return true;
            case ExifInterface.ORIENTATION_ROTATE_90: m.setValues(new float[] { 0, -1, h, 1, 0, 0, 0, 0, 1 }); return true;
            case ExifInterface.ORIENTATION_TRANSVERSE: m.setValues(new float[] { 0, -1, h, -1, 0, w, 0, 0, 1 }); return true;
            case ExifInterface.ORIENTATION_ROTATE_270: m.setValues(new float[] { 0, 1, 0, -1, 0, w, 0, 0, 1 }); return true;
            default: return false;
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] hash) {
        StringBuilder s = new StringBuilder();
        for (byte x : hash) s.append(String.format(java.util.Locale.US, "%02x", x));
        return s.toString();
    }

    /**
     * Copies a file piece by piece, so that its size takes no memory, and returns its hash. {@code to} may be null.
     * Every way to digest() goes through update(), also for an empty file: Fortify reports a hash made without it.
     */
    static String copy(File from, OutputStream to) throws IOException {
        try (InputStream is = IOProviderFactory.getInputStream(from)) {
            MessageDigest hash = sha256();
            byte[] buf = new byte[64 * 1024];
            int n = Math.max(0, is.read(buf));
            do {
                hash.update(buf, 0, n);
                if (to != null) to.write(buf, 0, n);
            } while ((n = is.read(buf)) > 0);
            return hex(hash.digest());
        }
    }

    // ------------------------------------------------------------------ sending and receiving

    /** A Mission Package with these photos, all of which must be here. The caller deletes it ({@link #dropPacked}). */
    File pack(String name, String manifest, Collection<String> shas) throws IOException {
        long size = 0;
        for (String sha : shas) size += IOProviderFactory.length(file(sha));
        File zip = new File(outgoing, name);
        lock.lock();
        try { make(outgoing); } finally { lock.unlock(); }
        if (dir.getUsableSpace() < KEEP_FREE + size) throw new Refused(Refused.Why.NO_SPACE, "not enough space to send photos", null);
        try (ZipOutputStream z = new ZipOutputStream(IOProviderFactory.getOutputStream(zip))) {
            // The photos are compressed as they are.
            z.setLevel(Deflater.NO_COMPRESSION);
            z.putNextEntry(new ZipEntry("MANIFEST/manifest.xml"));
            z.write(manifest.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            for (String sha : shas) {
                z.putNextEntry(new ZipEntry(name(sha)));
                copy(file(sha), z);
                z.closeEntry();
            }
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            dropPacked(zip);
            throw e;
        }
        return zip;
    }

    void dropPacked(File zip) { if (IOProviderFactory.exists(zip)) delete(zip); }

    /** The hash of a received file, or null when it is no photo this device takes. Its name is not looked at. */
    static String check(File f) {
        if (IOProviderFactory.length(f) > MAX_RECEIVED) return null;
        try {
            byte[] b = new byte[3];
            try (DataInputStream is = new DataInputStream(IOProviderFactory.getInputStream(f))) { is.readFully(b); }
            if ((b[0] & 0xff) != 0xff || (b[1] & 0xff) != 0xd8 || (b[2] & 0xff) != 0xff) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream is = new java.io.BufferedInputStream(IOProviderFactory.getInputStream(f))) { BitmapFactory.decodeStream(is, null, o); }
            if (o.outWidth <= 0 || o.outHeight <= 0 || Math.max(o.outWidth, o.outHeight) > MAX_RECEIVED_EDGE) return null;
            return copy(f, null);
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            Log.w(TAG, "could not read a received photo", e);
            return null;
        }
    }

    /**
     * Takes in a received file with this hash ({@link #check}). True when a card or draft here names
     * it; false when it waits for its card. Refused when there is no room for it. The source is left for the caller to delete.
     */
    boolean takeIn(String sha, File from) throws IOException {
        lock.lock();
        try { return takeInNow(sha, from); } finally { lock.unlock(); }
    }

    private boolean takeInNow(String sha, File from) throws IOException {
        boolean wanted = held().contains(sha);
        // It just came: a deletion under way is not about it.
        named(Collections.singleton(sha));
        if (wanted && has(sha)) return true;
        // Here still, but of no card any more: it waits like any other, or the next start would delete it.
        long spare = has(sha) ? IOProviderFactory.length(file(sha)) : 0;
        File to = new File(wanted ? dir : incoming, name(sha));
        make(incoming);
        long more = IOProviderFactory.exists(to) ? 0 : IOProviderFactory.length(from);
        if (!wanted && more > 0) {
            File[] waiting = files(incoming);
            long size = more;
            for (File f : waiting) size += IOProviderFactory.length(f);
            if (waiting.length >= MAX_WAITING || size > MAX_WAITING_BYTES) throw new Refused(Refused.Why.WAITING, "too many photos wait for a card", null);
        }
        room(more - spare);
        File part = new File(tmp, sha + ".part");
        try {
            try (OutputStream os = IOProviderFactory.getOutputStream(part)) {
                if (!sha.equals(copy(from, os))) throw new IOException("the file changed");
            }
            if (!IOProviderFactory.renameTo(part, to)) throw new IOException("could not move a received photo into place");
            used = counted() + more;
            if (spare > 0) deleteCounted(file(sha));
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            if (IOProviderFactory.exists(part)) IOProviderFactory.delete(part);
            throw new Refused(Refused.Why.FAILED, "could not take in a photo", e);
        }
        return wanted;
    }

    /** Moves photos that waited for a card, now that one names them; returns how many. All that wait when {@code shas} is null. */
    int adopt(Collection<String> shas) {
        File[] waiting = files(incoming);
        if (waiting.length == 0) return 0;
        Set<String> held = held();
        int n = 0;
        for (File f : waiting) {
            String sha = shaOf(f);
            if (!isPhoto(f) || shas != null && !shas.contains(sha) || !held.contains(sha)) continue;
            lock.lock();
            try {
                if (has(sha)) deleteCounted(f);
                else if (IOProviderFactory.renameTo(f, file(sha))) n++;
                else Log.w(TAG, "could not move " + f.getName() + " to its card");
            } finally { lock.unlock(); }
        }
        return n;
    }

    // ------------------------------------------------------------------ deleting

    /** What the open forms need now. */
    private Set<String> onForms() {
        Set<String> out = new HashSet<>();
        synchronized (forms) { for (Set<String> of : forms.values()) out.addAll(of); }
        return out;
    }

    /**
     * What cards, drafts and open forms need now. The forms are looked at first: a photo leaves its
     * form only once its card or draft has it, so it is found in one of them.
     */
    private Set<String> held() {
        Set<String> out = onForms();
        out.addAll(holders.held());
        return out;
    }

    /**
     * A card or a draft names these photos now. To be told after it does and before anything else
     * lets go of them, so that a deletion under way leaves them.
     */
    void named(Collection<String> shas) { synchronized (forms) { for (Deletion d : deletions) d.since.addAll(shas); } }

    /** Whether photos are being deleted, so that {@link #named} matters. */
    boolean deleting() { synchronized (forms) { return !deletions.isEmpty(); } }

    /**
     * Files on their way out, a few at a time ({@link #some}). A photo that was needed when it began
     * stays, and so does one that is needed since: that is asked again right before each file goes.
     */
    final class Deletion {
        /** What went. */
        final Found gone = new Found();
        private final Set<String> keep;
        /** Got a card, a draft or a form since this began. Guarded by {@link #forms}. */
        private final Set<String> since = new HashSet<>();
        private Iterator<File> left;
        /** Newer files beside the photos of cards stay. */
        private long at = Long.MAX_VALUE;
        private long busy, longest;

        /** {@code held}: what cards and drafts need stays too, not only what is on a form. */
        private Deletion(boolean held) {
            // Noted first, so that whatever gets a photo while the others are asked is not missed.
            synchronized (forms) { deletions.add(this); }
            try { keep = held ? held() : onForms(); } catch (RuntimeException e) { end(); throw e; }
        }

        private Deletion of(List<File> files) { left = files.iterator(); return this; }

        /** Deletes for about this long; true when there is nothing left to do. */
        boolean some(long ms) {
            long until = SystemClock.uptimeMillis() + ms;
            try {
                do {
                    if (!left.hasNext()) {
                        end();
                        return true;
                    }
                    one(left.next());
                } while (SystemClock.uptimeMillis() < until);
                return false;
            } catch (RuntimeException e) { end(); throw e; }
        }

        /** Nothing more is deleted. */
        void end() { synchronized (forms) { deletions.remove(this); } }

        private boolean needed(String sha) { synchronized (forms) { return keep.contains(sha) || since.contains(sha); } }

        private boolean newer(File f) {
            return at != Long.MAX_VALUE && !f.getParentFile().equals(dir) && IOProviderFactory.lastModified(f) > at;
        }

        private void one(File f) {
            lock.lock();
            long start = System.nanoTime();
            try {
                boolean photo = isPhoto(f);
                String sha = shaOf(f);
                if (photo && needed(sha) || newer(f)) return;
                long size = IOProviderFactory.length(f);
                // Moved to its card or deleted by another one meanwhile.
                if (size == 0 && !IOProviderFactory.exists(f) || !deleteCounted(f) || !photo) return;
                // Once, should it be in both folders.
                if (gone.shas.add(sha) && f.getParentFile().equals(incoming)) gone.waiting++;
                gone.bytes += size;
            } finally {
                long took = System.nanoTime() - start;
                busy += took;
                longest = Math.max(longest, took);
                lock.unlock();
            }
        }

        /** For the log: how long the lock was held. */
        String cost() { return busy / 1_000_000 + " ms, " + longest / 1_000_000 + " ms at most for one file"; }
    }

    private List<File> photosIn(File... folders) {
        List<File> out = new ArrayList<>();
        for (File d : folders) for (File f : files(d)) if (isPhoto(f)) out.add(f);
        return out;
    }

    /** Deletes the files of those of these photos nothing needs any more. */
    Deletion unheld(Collection<String> shas) {
        List<File> files = new ArrayList<>();
        for (String sha : shas) files.add(file(sha));
        return new Deletion(true).of(files);
    }

    /** Deletes every photo nothing needs; for a start, when all cards and drafts are known. */
    Deletion sweep() { return new Deletion(true).of(photosIn(dir)); }

    /** Deletes what an earlier run left half done: {@code tmp/}, packages, and received files no card asked for. */
    void tidy(long started) {
        for (File d : new File[] { tmp, outgoing }) for (File f : files(d)) if (IOProviderFactory.lastModified(f) < started) delete(f);
        lock.lock();
        try { counted(); } finally { lock.unlock(); }
        expire(started);
    }

    /** Deletes received files that waited too long for a card; at a start, and before more are taken in. Returns how many. */
    int expire(long now) {
        int n = 0;
        for (File f : files(incoming)) {
            lock.lock();
            try { if (IOProviderFactory.lastModified(f) < now - INCOMING_MS && deleteCounted(f)) n++; } finally { lock.unlock(); }
        }
        return n;
    }

    /**
     * Deletes the photos of a full removal that began at {@code at}: all but those held by what was
     * saved after it. {@code more} are other files of before it, to go with them. The empty folders
     * stay, as the camera may be about to write into one.
     */
    Deletion wipe(long at, List<File> more) {
        Deletion d = new Deletion(true);
        // What is being added or taken in right now is not from before.
        d.at = at;
        List<File> all = new ArrayList<>(more);
        all.addAll(photosIn(dir));
        for (File in : new File[] { tmp, incoming, outgoing }) all.addAll(Arrays.asList(files(in)));
        return d.of(all);
    }

    /** A removal the user asks for in Settings. {@code UNNEEDED}: what nothing here needs, also what waits for its card. */
    enum Removal { UNNEEDED, OLD, ALL }

    /** The photos a removal takes, or took. */
    static final class Found {
        final Set<String> shas = new HashSet<>();
        long bytes;
        /** Of these, how many came from another device for a card that is not here yet. */
        int waiting;
        /** How many drafts have photos among these that were never saved, so that no other device has them. */
        int drafts;
    }

    /** The files {@code what} is about; {@code old} are the photos that count as old. */
    private List<File> of(Removal what, Set<String> old) {
        if (what != Removal.OLD) return photosIn(dir, incoming);
        List<File> out = new ArrayList<>();
        for (File f : photosIn(dir)) if (old.contains(shaOf(f))) out.add(f);
        return out;
    }

    /**
     * The photos {@code what} takes; {@code old} are those that count as old. A photo being added at
     * this moment, whose form is still to get it, is in none of them.
     */
    Found find(Removal what, Set<String> old) {
        Found out = new Found();
        Set<String> keep = what == Removal.UNNEEDED ? held() : onForms();
        for (File f : of(what, old)) {
            if (keep.contains(shaOf(f))) continue;
            // Once, should it be in both folders.
            if (out.shas.add(shaOf(f)) && f.getParentFile().equals(incoming)) out.waiting++;
            out.bytes += IOProviderFactory.length(f);
        }
        return out;
    }

    /** Deletes those of {@code asked} that {@code what} still takes. What cards say about them stays. */
    Deletion remove(Removal what, Set<String> old, Set<String> asked) {
        Deletion d = new Deletion(what == Removal.UNNEEDED);
        List<File> files = new ArrayList<>();
        for (File f : of(what, old)) if (asked.contains(shaOf(f))) files.add(f);
        return d.of(files);
    }

    private static boolean isPhoto(File f) { return f.getName().endsWith(END) && Photo.isSha(shaOf(f)); }
    private static String shaOf(File f) { return f.getName().substring(0, Math.max(0, f.getName().length() - END.length())); }

    private static File[] files(File d) {
        File[] list = IOProviderFactory.exists(d) ? IOProviderFactory.listFiles(d) : null;
        return list == null ? new File[0] : list;
    }

    private static boolean delete(File f) {
        if (IOProviderFactory.delete(f)) return true;
        Log.w(TAG, "could not delete " + f.getName());
        return false;
    }

    /** Deletes a photo here or in {@code incoming/}. */
    private boolean deleteCounted(File f) {
        long size = isPhoto(f) ? IOProviderFactory.length(f) : 0;
        if (!delete(f)) return false;
        if (used >= 0) used -= size;
        return true;
    }

    /** Debug: how many photos are here and what is in the folders beside them. */
    String stats() {
        int open;
        synchronized (forms) { open = forms.size(); }
        lock.lock();
        try {
            return "files=" + photosIn(dir).size() + " tmp=" + files(tmp).length + " incoming=" + files(incoming).length + " outgoing=" + files(outgoing).length + " held=" + held().size() + " forms=" + open + " bytes=" + counted();
        } finally { lock.unlock(); }
    }
}
