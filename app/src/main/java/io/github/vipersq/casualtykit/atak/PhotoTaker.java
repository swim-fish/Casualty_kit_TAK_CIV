package io.github.vipersq.casualtykit.atak;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import com.atakmap.android.ipc.AtakBroadcast;
import com.atakmap.android.maps.MapView;
import com.atakmap.android.util.FileProviderHelper;
import com.atakmap.app.ATAKActivity;
import com.atakmap.coremap.log.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import io.github.vipersq.casualtykit.core.Photo;

/**
 * Gets a picture from the camera app or a file picker and makes a photo of it, one at a time on a
 * thread of its own. ATAK's activity starts the other app, as a plugin has none, and ATAK passes the
 * result on as {@link ATAKActivity#ACTIVITY_FINISHED}. The user may have gone to another card by
 * then, so a photo is handed over with the card it was asked for. Used on the UI thread.
 */
final class PhotoTaker {
    private static final String TAG = "CasualtyKit";
    /** Request codes from here on, another one for each request: a late result is not taken for the next one's. */
    static final int REQUEST = 0x434b0100;
    /** A picked file larger than this is no photo a phone took. */
    private static final long MAX_PICKED = 100L * 1024 * 1024;

    enum Problem { NO_PERMISSION, NO_CAMERA, NO_PICKER, UNREADABLE, NO_SPACE, FULL, FAILED }

    interface Listener {
        /** A photo for this card began to be made. */
        void making(String card);
        /** {@code photo} was made, or was not because of {@code problem}; both null when the user went back without one. */
        void done(Job job, Photo photo, Problem problem);
    }

    /** One photo asked for. */
    static final class Job {
        final String card;
        /** The form of a card never saved, as it was when asked; null for a saved one. */
        final String newForm;
        private final int code;
        private final boolean camera;
        private File in;
        /** What the photo was for was given up meanwhile. */
        boolean dropped;
        private Job(String card, String newForm, int code, boolean camera) { this.card = card; this.newForm = newForm; this.code = code; this.camera = camera; }
    }

    private final Repo repo;
    private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService thread = Executors.newSingleThreadExecutor(r -> new Thread(r, "casualtykit-photo"));
    /** The camera or picker is open for this one. */
    private Job pending;
    /** Photos being made and not handed over yet. */
    private final List<Job> jobs = new ArrayList<>();
    private int asked;
    private boolean disposed;

    private final BroadcastReceiver finished = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            Job j = pending;
            // Also sent for other tools, and after a camera that could not be started.
            if (j == null || i.getIntExtra("requestCode", -1) != j.code) return;
            pending = null;
            Intent data = i.getParcelableExtra("data");
            Uri picked = data == null ? null : data.getData();
            if (i.getIntExtra("resultCode", Activity.RESULT_CANCELED) != Activity.RESULT_OK || !j.camera && picked == null) {
                delete(j.in);
                listener.done(j, null, null);
                return;
            }
            make(j, j.camera ? null : picked);
        }
    };

    PhotoTaker(Repo repo, Listener listener) {
        this.repo = repo;
        this.listener = listener;
        AtakBroadcast.DocumentedIntentFilter f = new AtakBroadcast.DocumentedIntentFilter();
        f.addAction(ATAKActivity.ACTIVITY_FINISHED, "A photo for a casualty card was taken or picked");
        AtakBroadcast.getInstance().registerReceiver(finished, f);
    }

    void dispose() {
        disposed = true;
        AtakBroadcast.getInstance().unregisterReceiver(finished);
        // What is left in tmp/ is deleted at the next start.
        thread.shutdownNow();
        pending = null;
        jobs.clear();
    }

    /** Opens the camera app; null when it was started. */
    Problem camera(String card, String newForm) {
        Context atak = MapView.getMapView().getContext();
        Job j = next(card, newForm, true);
        try {
            j.in = repo.newPhotoTemp();
            Uri out = FileProviderHelper.fromFile(atak, j.in);
            return start(j, new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, out)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION), Problem.NO_CAMERA);
        } catch (IOException | IllegalArgumentException e) {
            Log.e(TAG, "no place for the camera's picture", e);
            pending = null;
            return Problem.FAILED;
        }
    }

    /** Opens the picker for pictures; null when it was started. */
    Problem pick(String card, String newForm) {
        return start(next(card, newForm, false),
                new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), Problem.NO_PICKER);
    }

    private Job next(String card, String newForm, boolean camera) {
        // One that never came back: its camera is gone.
        if (pending != null) delete(pending.in);
        return pending = new Job(card, newForm, REQUEST + asked++ % 0x1000, camera);
    }

    private Problem start(Job j, Intent i, Problem noApp) {
        try {
            ((Activity) MapView.getMapView().getContext()).startActivityForResult(i, j.code);
            return null;
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "could not open the " + (j.camera ? "camera" : "picker") + ": " + e.getMessage());
            pending = null;
            delete(j.in);
            // The camera refuses when ATAK, which lists the camera permission, was not given it.
            return e instanceof SecurityException && j.camera ? Problem.NO_PERMISSION : noApp;
        }
    }

    /** How many photos of this card are being made. */
    int making(String card) {
        int n = 0;
        for (Job j : jobs) if (j.card.equals(card)) n++;
        return n;
    }

    /** What was edited on this card, or on every card when null, is given up: also a photo still on its way. */
    void drop(String card) {
        if (pending != null && (card == null || pending.card.equals(card))) pending.dropped = true;
        for (Job j : jobs) if (card == null || j.card.equals(card)) j.dropped = true;
    }

    private void make(final Job j, final Uri picked) {
        final long time = System.currentTimeMillis();
        jobs.add(j);
        listener.making(j.card);
        run(() -> {
            Photo made = null;
            Problem problem = null;
            try {
                if (picked != null) { j.in = repo.newPhotoTemp(); copy(picked, j.in); }
                made = repo.addPhoto(j.card, j.in, time);
            } catch (AttachmentStore.Refused e) {
                Log.w(TAG, "no photo: " + e.getMessage(), e);
                problem = Problem.valueOf(e.why.name());
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "could not read what was picked", e);
                problem = Problem.UNREADABLE;
            }
            delete(j.in);
            final Photo photo = made;
            final Problem why = problem;
            ui.post(() -> {
                if (disposed) return;
                jobs.remove(j);
                listener.done(j, photo, why);
            });
        });
    }

    private static void copy(Uri from, File to) throws IOException {
        try (InputStream is = MapView.getMapView().getContext().getContentResolver().openInputStream(from); OutputStream os = new FileOutputStream(to)) {
            if (is == null) throw new IOException("nothing to read");
            byte[] buf = new byte[64 * 1024];
            long all = 0;
            for (int n; (n = is.read(buf)) > 0; ) {
                if ((all += n) > MAX_PICKED) throw new IOException("too large for a photo");
                os.write(buf, 0, n);
            }
        }
    }

    /** Runs {@code r} on the photo thread, after the photos being made; not at all once disposed. */
    void run(Runnable r) {
        try { thread.execute(r); } catch (RejectedExecutionException ignored) { }
    }

    private static void delete(File f) {
        if (f != null && f.exists() && !f.delete()) Log.w(TAG, "could not delete " + f.getName());
    }
}
