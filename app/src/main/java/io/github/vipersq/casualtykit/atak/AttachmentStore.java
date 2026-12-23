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

import com.atakmap.coremap.io.IOProviderFactory;
import com.atakmap.coremap.log.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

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
    static final int LONG_EDGE = 1600, QUALITY = 80;
    /** Not below this much free space: ATAK and the card database need it more than a photo. */
    private static final long KEEP_FREE = 50L * 1024 * 1024;
    /** A received file no card has named by then is deleted. */
    static final long INCOMING_MS = 24L * 60 * 60 * 1000;
    private static final String END = ".jpg";

    /** The photos cards and drafts need, by hash; asked when files are about to be deleted. */
    interface Holders { Set<String> held(); }

    /** Why a photo was not added. Nothing was written. */
    static final class Refused extends IOException {
        enum Why { UNREADABLE, NO_SPACE, FAILED }
        final Why why;
        Refused(Why why, String what, Throwable cause) { super(what, cause); this.why = why; }
    }

    private final File dir, tmp, incoming;
    private final Holders holders;
    /** Photos added to a form that is still open, by card. */
    private final Map<String, Set<String>> forms = new HashMap<>();

    AttachmentStore(File dir, Holders holders) {
        this.dir = dir;
        this.holders = holders;
        tmp = new File(dir, "tmp");
        incoming = new File(dir, "incoming");
    }

    /** Where the file of a photo is or would be. */
    File file(String sha) {
        if (!Photo.isSha(sha)) throw new IllegalArgumentException("not a SHA-256: " + sha);
        return new File(dir, sha + END);
    }

    boolean has(String sha) { return IOProviderFactory.exists(file(sha)); }

    /** The JPEG of a photo that is here. */
    byte[] read(String sha) throws IOException {
        try (java.io.InputStream is = IOProviderFactory.getInputStream(file(sha))) {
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

    private void make() throws IOException {
        for (File d : new File[] { dir, tmp })
            if (!IOProviderFactory.exists(d) && !IOProviderFactory.mkdirs(d) && !IOProviderFactory.exists(d)) throw new IOException("could not make " + d);
        // Without it a media scan would list the photos in the gallery.
        File hide = new File(dir, ".nomedia");
        if (!hide.exists() && !hide.createNewFile() && !hide.exists()) throw new IOException("could not make " + hide);
    }

    // ------------------------------------------------------------------ adding

    /**
     * Makes a photo of the picture in {@code in} for the open form of {@code card}, which holds the
     * file until {@link #release}. Takes a good part of a second: not on the UI thread.
     */
    Photo add(String card, File in, long time) throws Refused {
        Made m;
        try {
            m = shrink(in);
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            throw new Refused(Refused.Why.UNREADABLE, "could not read the picture", e);
        }
        String sha = sha(m.jpeg);
        place(card, sha, m.jpeg);
        return new Photo(time, sha, m.jpeg.length, m.width, m.height, "");
    }

    /** Writes the file, which has its name only once it is whole, and notes it for the form. */
    private synchronized void place(String card, String sha, byte[] jpeg) throws Refused {
        File part = new File(tmp, sha + ".part"), f = file(sha);
        try {
            make();
            if (dir.getUsableSpace() < KEEP_FREE + jpeg.length) throw new Refused(Refused.Why.NO_SPACE, "not enough space for a photo", null);
            try (OutputStream os = IOProviderFactory.getOutputStream(part)) { os.write(jpeg); }
            // Also when it is there already: its time then says it was added after a wipe began.
            if (!IOProviderFactory.renameTo(part, f)) throw new IOException("could not move the photo into place");
        } catch (Refused e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            if (IOProviderFactory.exists(part)) IOProviderFactory.delete(part);
            throw new Refused(Refused.Why.FAILED, "could not write the photo", e);
        }
        Set<String> of = forms.get(card);
        if (of == null) forms.put(card, of = new HashSet<>());
        of.add(sha);
    }

    /** The form of {@code card} was saved or given up. Returns the photos only noted for it, to be checked. */
    synchronized Set<String> release(String card) {
        Set<String> of = forms.remove(card);
        return of == null ? new HashSet<String>() : of;
    }

    /** No form holds a photo any more: everything is being removed. */
    synchronized void releaseAll() { forms.clear(); }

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
            if (!to.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)) throw new IOException("could not write a JPEG");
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

    private static String sha(byte[] b) {
        try {
            StringBuilder s = new StringBuilder();
            for (byte x : MessageDigest.getInstance("SHA-256").digest(b)) s.append(String.format(java.util.Locale.US, "%02x", x));
            return s.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ deleting

    /** What cards, drafts and open forms need now. */
    private Set<String> held() {
        Set<String> out = new HashSet<>(holders.held());
        for (Set<String> of : forms.values()) out.addAll(of);
        return out;
    }

    /** Deletes the files of those of these photos nothing needs any more; returns how many. */
    synchronized int deleteUnheld(Collection<String> shas) {
        Set<String> held = held();
        int n = 0;
        for (String sha : shas) {
            File f = file(sha);
            if (!held.contains(sha) && IOProviderFactory.exists(f) && delete(f)) n++;
        }
        return n;
    }

    /** Deletes every photo nothing needs; for a start, when all cards and drafts are known. */
    synchronized int sweep() {
        Set<String> held = held();
        int n = 0;
        for (File f : files(dir)) if (isPhoto(f) && !held.contains(shaOf(f)) && delete(f)) n++;
        return n;
    }

    /** Deletes what an earlier run left half done: {@code tmp/}, and received files no card asked for. */
    synchronized void tidy(long started) {
        for (File f : files(tmp)) if (IOProviderFactory.lastModified(f) < started) delete(f);
        for (File f : files(incoming)) if (IOProviderFactory.lastModified(f) < started - INCOMING_MS) delete(f);
    }

    /**
     * Deletes the photos as a full removal does the cards: with {@code keepLive} all but those held
     * by what was saved after it began, else, on the next start, all but those newer than {@code at}.
     */
    synchronized void wipe(long at, boolean keepLive) {
        Set<String> held = keepLive ? held() : new HashSet<String>();
        boolean left = false;
        for (File f : files(dir)) {
            if (!isPhoto(f)) continue;
            if (keepLive ? held.contains(shaOf(f)) : IOProviderFactory.lastModified(f) > at) left = true;
            else delete(f);
        }
        for (File d : new File[] { tmp, incoming }) for (File f : files(d)) {
            // A photo being added right now is not from before.
            if (IOProviderFactory.lastModified(f) > at) left = true; else delete(f);
        }
        if (left) return;
        for (File f : new File[] { tmp, incoming, new File(dir, ".nomedia"), dir }) if (IOProviderFactory.exists(f)) delete(f);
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

    /** Debug: how many photos are here and what is in {@code tmp/} and {@code incoming/}. */
    synchronized String stats() {
        int n = 0;
        for (File f : files(dir)) if (isPhoto(f)) n++;
        return "files=" + n + " tmp=" + files(tmp).length + " incoming=" + files(incoming).length + " held=" + held().size() + " forms=" + forms.size();
    }
}
