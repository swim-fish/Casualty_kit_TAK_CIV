package io.github.vipersq.casualtykit.atak;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;

import com.atakmap.coremap.log.Log;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * The images of photos on one screen: read off the UI thread at about the size shown, kept while the
 * screen is, and given back by {@link #clear}, not left for the garbage collector. UI thread.
 */
final class PhotoImages {
    /** No image is held larger than this, at 4 bytes a pixel 16 MB. Photos made here are below it. */
    static final int MAX_EDGE = 2048;

    private final Repo repo;
    private final PhotoTaker thread;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, Bitmap> images = new HashMap<>();
    /** The view each image is shown in, or will be. */
    private final Map<String, ImageView> views = new HashMap<>();
    /** Goes up when the images are given back, so one read too late is not shown. */
    private int shown;

    PhotoImages(Repo repo, PhotoTaker thread) { this.repo = repo; this.thread = thread; }

    /** Shows the photo in {@code view}, now or when it was read; at least {@code edge} pixels on its long edge when it has them. */
    void show(final String sha, ImageView view, final int edge) {
        boolean reading = views.put(sha, view) != null && images.get(sha) == null;
        Bitmap b = images.get(sha);
        if (b != null) { view.setImageBitmap(b); return; }
        if (reading) return;
        final int of = shown;
        thread.run(() -> {
            final Bitmap read = read(sha, edge);
            if (read == null) return;
            ui.post(() -> {
                ImageView v = views.get(sha);
                if (of != shown || v == null) { read.recycle(); return; }
                images.put(sha, read);
                v.setImageBitmap(read);
            });
        });
    }

    /** By how much to divide a photo {@code size} pixels long that is shown at {@code edge}: a received one may be larger than those made here. */
    static int sample(int size, int edge) {
        int by = 1;
        while (size / (by * 2) >= edge || size / by > MAX_EDGE) by *= 2;
        return by;
    }

    private Bitmap read(String sha, int edge) {
        try {
            byte[] jpeg = repo.photoBytes(sha);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
            int size = sample(Math.max(o.outWidth, o.outHeight), edge);
            o = new BitmapFactory.Options();
            o.inSampleSize = size;
            return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            Log.w("CasualtyKit", "could not show photo " + sha, e);
            return null;
        }
    }

    void clear() {
        shown++;
        for (ImageView v : views.values()) v.setImageDrawable(null);
        for (Bitmap b : images.values()) b.recycle();
        views.clear();
        images.clear();
    }
}
