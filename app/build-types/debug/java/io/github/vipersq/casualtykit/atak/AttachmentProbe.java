package io.github.vipersq.casualtykit.atak;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;

import com.atakmap.android.ipc.AtakBroadcast;
import com.atakmap.android.maps.MapView;
import com.atakmap.android.missionpackage.api.MissionPackageApi;
import com.atakmap.android.missionpackage.file.MissionPackageContent;
import com.atakmap.android.missionpackage.file.MissionPackageManifest;
import com.atakmap.android.util.FileProviderHelper;
import com.atakmap.app.ATAKActivity;
import com.atakmap.coremap.cot.event.CotEvent;
import com.atakmap.coremap.filesystem.FileSystemUtils;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Locale;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.Photo;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardCot;
import io.github.vipersq.casualtykit.core.crdt.Digest;
import io.github.vipersq.casualtykit.core.crdt.Entry;
import io.github.vipersq.casualtykit.core.store.Draft;

/**
 * Debug builds only, from {@code app/build-types/debug}: photos of {@code docs/plans/photo-attachments.md} from adb. The
 * first ops are of step 0, which asked what ATAK does; the {@code att}, {@code atts} and
 * {@code wipe} ones work the real photo store.
 *
 * <pre>
 * op attinject --es uid U [--es cap TEXT] [--es by CALLSIGN]   a card with an att record from a "0.8 device" arrives (AT1)
 * op attcheck  --es uid U                   att records, live count and digest state of a card (AT1)
 * op camera    [--es shrink true]           ACTION_IMAGE_CAPTURE from ATAK's activity (AT2)
 * op pick      [--es shrink true]           ACTION_GET_CONTENT image/* (AT2)
 * op shrink    --es path FILE               1600 px, JPEG 80, no EXIF; logs size and time (AT10)
 * op mpsend    --es to CONTACT_UID [--es path FILE]   CreateTempManifest(name, false, true, action) (AT13)
 * op whoami                               this device's uid and callsign, and the contacts ATAK knows
 * op att       --es uid U [--es path FILE] [--es cap TEXT] [--ez draft true] [--ez send true]
 *                                        a photo on a card, of FILE or a made-up picture; kept in the card's draft or saved
 * op attmany   --es uid U [--ei n 10]     that many made-up photos on a saved card, with captions; saved, not sent
 * op attsend   --es uid U --es to CONTACT_UID[,...]   sends the photos of a card, without the contact list
 * op attbulk   --es uid PREFIX --ei n 2000 --ei photos 200   that many cards, and two photos on so many of them; saved, not sent
 * op attfill   --es uid PREFIX [--ei n 10]   photos on the cards of attbulk, up to n on each, until the limit on photos refuses one
 * op uiwatch   [--ez on false]           the longest hold-up of the UI thread since the last uiwatch; watches on unless told to stop
 * op attover   --es uid U               at the limit: adds and receives a photo for a test card, then saves an edit of it; logs what became of each
 * op attbig    --es uid U               a picture of 8000 x 6000 for a test card, and one too large received; neither is saved on it
 * op others                             how many cards are stored, and the hash of each that is not a CASKIT-E2E- one: dump is too long for logcat with thousands
 * op photolimit [--ei index 0..3]       the limit on photos, set first when index is given
 * op reload                             stops the plugin and starts it again, ATAK stays
 * op digestsize                           how large this device's digest is and how long it takes to make
 * op attremove --es uid U --es sha S     takes a photo off a card, saved and not sent
 * op atts                                 the photo files, and the photos of every card and draft
 * op wipe      --es uid PREFIX           full removal, refused unless every card and draft here starts with PREFIX
 * </pre>
 *
 * Results go to logcat under tag {@value #TAG}. Files go to {@code atak/tools/casualtykit/probe/}.
 */
final class AttachmentProbe implements DebugCommands.Extra {
    static final String TAG = "CasualtyKitProbe";
    static final String ACTION_RECEIVED = "io.github.vipersq.casualtykit.PROBE_ATTACHMENTS_RECEIVED";
    private static final int REQ_CAMERA = 0x434b31, REQ_PICK = 0x434b32;
    private static final String PROBE_DEVICE = "probe-0.8";
    private static final int LONG_EDGE = 1600, QUALITY = 80;

    private final Repo repo;
    private boolean shrinkAfter;
    private File cameraOut;

    AttachmentProbe(Repo repo) { this.repo = repo; }

    private final BroadcastReceiver activityFinished = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int req = i.getIntExtra("requestCode", -1), res = i.getIntExtra("resultCode", 0);
            if (req != REQ_CAMERA && req != REQ_PICK) return;
            Intent data = i.getParcelableExtra("data");
            Log.i(TAG, "ACTIVITY_FINISHED requestCode=" + (req == REQ_CAMERA ? "camera" : "pick")
                    + " resultCode=" + res + " (ok=" + Activity.RESULT_OK + ") data=" + (data == null ? "null" : data.getData()));
            if (res != Activity.RESULT_OK) return;
            final File in;
            if (req == REQ_CAMERA) {
                in = cameraOut;
                Log.i(TAG, "camera output " + in + " exists=" + (in != null && in.exists()) + " bytes=" + (in == null ? 0 : in.length()));
            } else {
                Uri u = data == null ? null : data.getData();
                if (u == null) { Log.i(TAG, "pick returned no uri"); return; }
                in = new File(dir(), "picked.jpg");
                long t0 = SystemClock.elapsedRealtime();
                try (InputStream is = c.getContentResolver().openInputStream(u); OutputStream os = new FileOutputStream(in)) {
                    byte[] buf = new byte[64 * 1024];
                    for (int n; (n = is.read(buf)) > 0; ) os.write(buf, 0, n);
                    Log.i(TAG, "pick copied " + u + " " + in.length() + " bytes in " + (SystemClock.elapsedRealtime() - t0) + " ms");
                } catch (Exception e) { Log.e(TAG, "pick read failed for " + u, e); return; }
            }
            if (shrinkAfter && in != null && in.exists()) new Thread(() -> shrink(in), "casualtykit-photo").start();
        }
    };

    private final BroadcastReceiver received = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String from = i.getStringExtra(MissionPackageApi.INTENT_EXTRA_SENDERCALLSIGN);
            MissionPackageManifest m = i.getParcelableExtra(MissionPackageApi.INTENT_EXTRA_MISSIONPACKAGEMANIFEST);
            Log.i(TAG, "received broadcast from=" + from + " manifest=" + (m == null ? "null" : m.getName())
                    + " notificationId=" + i.getIntExtra(MissionPackageApi.INTENT_EXTRA_NOTIFICATION_ID, -1));
            if (m == null) return;
            String zip = m.getPath();
            Log.i(TAG, "received zip " + zip + " exists=" + (zip != null && new File(zip).exists()));
            for (MissionPackageContent f : m.getFiles()) {
                com.atakmap.android.missionpackage.file.NameValuePair p = f.getParameter(MissionPackageContent.PARAMETER_LOCALPATH);
                String path = p == null ? null : p.getValue();
                File file = path == null ? null : new File(path);
                Log.i(TAG, "received file zipEntry=" + f.getManifestUid() + " localpath=" + path
                        + " exists=" + (file != null && file.exists()) + " bytes=" + (file == null ? 0 : file.length())
                        + " sha=" + (file != null && file.exists() ? sha(file) : "-"));
            }
        }
    };

    @Override public void register() {
        AtakBroadcast.DocumentedIntentFilter f = new AtakBroadcast.DocumentedIntentFilter();
        f.addAction(ATAKActivity.ACTIVITY_FINISHED, "Debug: camera and pick results for the photo probe");
        AtakBroadcast.getInstance().registerReceiver(activityFinished, f);
        AtakBroadcast.DocumentedIntentFilter r = new AtakBroadcast.DocumentedIntentFilter();
        r.addAction(ACTION_RECEIVED, "Debug: a photo probe package was received and extracted");
        AtakBroadcast.getInstance().registerReceiver(received, r);
    }

    @Override public void unregister() {
        ui.removeCallbacks(uiTick);
        try { AtakBroadcast.getInstance().unregisterReceiver(activityFinished); } catch (Exception ignored) { }
        try { AtakBroadcast.getInstance().unregisterReceiver(received); } catch (Exception ignored) { }
    }

    /** Handles the op, or returns false when it is not one of the probe's. */
    @Override public boolean handle(String op, Intent i) throws Exception {
        String uid = i.getStringExtra("uid");
        switch (op) {
            case "attinject": attInject(uid, i, i.getStringExtra("cap")); return true;
            case "attcheck": attCheck(uid); return true;
            case "camera": shrinkAfter = "true".equals(i.getStringExtra("shrink")); camera(); return true;
            case "pick": shrinkAfter = "true".equals(i.getStringExtra("shrink")); pick(); return true;
            case "shrink": {
                final File in = new File(i.getStringExtra("path"));
                new Thread(() -> shrink(in), "casualtykit-photo").start();
                return true;
            }
            case "whoami": {
                Log.i(TAG, "whoami uid=" + MapView.getDeviceUid() + " callsign=" + MapView.getMapView().getDeviceCallsign());
                for (com.atakmap.android.contact.Contact c : com.atakmap.android.contact.Contacts.getInstance().getAllContacts())
                    Log.i(TAG, "contact uid=" + c.getUID() + " name=" + c.getName());
                return true;
            }
            case "att": att(uid, i); return true;
            case "attbulk": attBulk(uid, i.getIntExtra("n", 100), i.getIntExtra("photos", 10)); return true;
            case "attfill": attFill(uid, i.getIntExtra("n", Photo.MAX_PER_CARD)); return true;
            case "uiwatch": watch(i.getBooleanExtra("on", true)); return true;
            case "attover": attOver(uid); return true;
            case "attbig": attBig(uid); return true;
            case "others":
                new Thread(() -> {
                    try {
                        java.util.List<String> rows = repo.storedHashes();
                        int n = 0;
                        for (String r : rows) if (!isTest(r)) { n++; Log.i(TAG, "others stored " + r); }
                        Log.i(TAG, "others count: " + rows.size() + " stored, " + n + " not test cards");
                    } catch (Exception e) { Log.e(TAG, "others failed", e); }
                }, "casualtykit-others").start();
                return true;
            case "photolimit":
                if (i.hasExtra("index")) PhotoLimit.set(i.getIntExtra("index", 1));
                Log.i(TAG, "photolimit index=" + PhotoLimit.index() + " bytes=" + PhotoLimit.bytes() + " used=" + repo.photosUsed() + " full=" + repo.photosFull());
                return true;
            case "reload": reload(); return true;
            case "digestsize": Log.i(TAG, "digestsize " + repo.digestStats()); return true;
            case "attmany": attMany(uid, i.getIntExtra("n", Photo.MAX_PER_CARD)); return true;
            case "attremove": {
                Casualty c = form(uid);
                String sha = i.getStringExtra("sha");
                boolean had = false;
                for (java.util.Iterator<Photo> at = c.photos.iterator(); at.hasNext(); ) if (at.next().sha.equals(sha)) { at.remove(); had = true; }
                repo.save(c, repo.snapshot(uid), false);
                Log.i(TAG, "attremove " + uid + " removed=" + had);
                return true;
            }
            case "atts": atts(); return true;
            // Sends the photos of a test card as the pane does, without ATAK's contact list.
            case "attsend": {
                java.util.List<String> shas = new java.util.ArrayList<>();
                for (Photo p : form(uid).photos) if (repo.hasPhoto(p.sha)) shas.add(p.sha);
                repo.transfer.send(uid, form(uid).label(), shas, i.getStringExtra("to").split(","));
                return true;
            }
            case "wipe": wipe(uid); return true;
            case "mpsend": mpSend(i.getStringExtra("to"), i.getStringExtra("path")); return true;
            default: return false;
        }
    }

    private static File dir() {
        File d = FileSystemUtils.getItem("tools/casualtykit/probe");
        if (!d.exists() && !d.mkdirs()) Log.w(TAG, "could not make " + d);
        return d;
    }

    private Casualty form(String uid) {
        Casualty c = repo.store.get(uid);
        if (c == null) throw new IllegalArgumentException("no card " + uid);
        return CotCodec.casualtyFromCot(CotCodec.toCot(c, System.currentTimeMillis(), Repo.STALE_MS));
    }

    private void att(final String uid, final Intent i) throws Exception {
        final String path = i.getStringExtra("path");
        final long now = System.currentTimeMillis();
        form(uid);
        new Thread(() -> {
            try {
                final File in = path != null ? new File(path) : testJpeg();
                final Photo p = repo.addPhoto(uid, in, now).withCaption(i.getStringExtra("cap"));
                Log.i(TAG, "att " + uid + " made " + p.sha + " " + p.width + "x" + p.height + " " + p.size + " bytes in " + (System.currentTimeMillis() - now) + " ms");
                MapView.getMapView().post(() -> {
                    Draft had = repo.draft(uid);
                    Casualty c = had == null ? form(uid) : had.casualty();
                    c.photos.add(p);
                    boolean draft = i.getBooleanExtra("draft", false);
                    if (draft) repo.keepDraft(new Draft(uid, had == null ? CardCot.toCot(repo.snapshot(uid), 0L, 0L) : had.base, Draft.textOf(c),
                            new java.util.HashMap<>(), false, now, now));
                    else { repo.save(c, had == null ? repo.snapshot(uid) : had.baseCard(), i.getBooleanExtra("send", false)); repo.dropDraft(uid); }
                    repo.releasePhotos(uid);
                    Log.i(TAG, "att " + uid + (draft ? " kept in the draft" : " saved"));
                });
            } catch (Exception e) { Log.e(TAG, "att failed for " + uid, e); }
        }, "casualtykit-photo").start();
    }

    private void attMany(final String uid, final int n) {
        final Casualty c = form(uid);
        new Thread(() -> {
            try {
                for (int k = 1; k <= n; k++) {
                    Bitmap b = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888);
                    b.eraseColor(Color.HSVToColor(new float[] { 360f * k / n, 0.5f, 0.6f }));
                    File f = new File(dir(), "many.jpg");
                    try (OutputStream os = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.JPEG, 90, os); }
                    b.recycle();
                    c.photos.add(repo.addPhoto(uid, f, System.currentTimeMillis()).withCaption("TEST PHOTO " + k));
                    if (!f.delete()) Log.w(TAG, "could not delete " + f);
                }
                MapView.getMapView().post(() -> {
                    repo.save(c, repo.snapshot(uid), false);
                    repo.releasePhotos(uid);
                    Log.i(TAG, "attmany " + uid + " saved " + n);
                });
            } catch (Exception e) { Log.e(TAG, "attmany failed for " + uid, e); }
        }, "casualtykit-photo").start();
    }

    /** Many cards of the incident TEST-BULK, two photos on some, spread evenly. The pictures are noise, so about as large as real ones. */
    private void attBulk(final String prefix, final int n, final int withPhotos) {
        if (prefix == null || !prefix.startsWith("CASKIT-E2E-")) { Log.i(TAG, "attbulk needs a CASKIT-E2E- prefix"); return; }
        new Thread(() -> {
            try {
                long start = SystemClock.uptimeMillis();
                java.util.Random random = new java.util.Random(1);
                int each = withPhotos == 0 ? n + 1 : Math.max(1, n / withPhotos);
                for (int k = 0; k < n; k++) {
                    final Casualty c = new Casualty();
                    c.uid = String.format(Locale.US, "%s%05d", prefix, k);
                    c.rosterId = String.format(Locale.US, "TB%05d", k);
                    c.name = "TEST BULK " + k;
                    c.incident = "TEST-BULK";
                    c.lat = 0.5 + (k / 50) * 0.0005; c.lon = 0.5 + (k % 50) * 0.0005; // at sea
                    c.timeOfInjury = System.currentTimeMillis() - 600000;
                    if (k % each == 0) for (int p = 0; p < 2; p++) {
                        int[] px = new int[400 * 300];
                        for (int x = 0; x < px.length; x++) px[x] = 0xff000000 | random.nextInt(0x1000000);
                        Bitmap small = Bitmap.createBitmap(px, 400, 300, Bitmap.Config.ARGB_8888), b = Bitmap.createScaledBitmap(small, 1600, 1200, true);
                        File f = new File(dir(), "bulk.jpg");
                        try (OutputStream os = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.JPEG, 90, os); }
                        small.recycle(); b.recycle();
                        c.photos.add(repo.addPhoto(c.uid, f, System.currentTimeMillis()));
                        if (!f.delete()) Log.w(TAG, "could not delete " + f);
                    }
                    java.util.concurrent.CountDownLatch saved = new java.util.concurrent.CountDownLatch(1);
                    MapView.getMapView().post(() -> {
                        try { repo.save(c, new Card(c.uid), false); repo.releasePhotos(c.uid); }
                        catch (Exception e) { Log.e(TAG, "attbulk could not save " + c.uid, e); }
                        finally { saved.countDown(); }
                    });
                    saved.await();
                }
                Log.i(TAG, "attbulk saved " + n + " cards in " + (SystemClock.uptimeMillis() - start) + " ms");
            } catch (Exception e) { Log.e(TAG, "attbulk failed", e); }
        }, "casualtykit-photo").start();
    }

    /** A picture of noise, about as large as a real photo once it is made smaller. */
    private static void noise(java.util.Random random, File f) throws Exception {
        int[] px = new int[400 * 300];
        for (int x = 0; x < px.length; x++) px[x] = 0xff000000 | random.nextInt(0x1000000);
        Bitmap small = Bitmap.createBitmap(px, 400, 300, Bitmap.Config.ARGB_8888), b = Bitmap.createScaledBitmap(small, 1600, 1200, true);
        try (OutputStream os = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.JPEG, 90, os); }
        small.recycle(); b.recycle();
    }

    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private long uiLast, uiLongest;
    private final Runnable uiTick = new Runnable() {
        @Override public void run() {
            long now = SystemClock.uptimeMillis();
            uiLongest = Math.max(uiLongest, now - uiLast);
            uiLast = now;
            ui.postDelayed(this, 10);
        }
    };

    /** Logs the longest time the UI thread did not get to a message since the last call. */
    private void watch(boolean on) {
        long now = SystemClock.uptimeMillis();
        if (uiLast > 0) Log.i(TAG, "uiwatch longest=" + Math.max(uiLongest, now - uiLast) + " ms");
        ui.removeCallbacks(uiTick);
        uiLongest = 0;
        uiLast = on ? now : 0;
        if (on) ui.post(uiTick);
    }

    private static boolean isTest(String uid) { return uid != null && uid.startsWith("CASKIT-E2E-"); }

    private void attFill(final String prefix, final int each) {
        if (!isTest(prefix)) { Log.i(TAG, "attfill needs a CASKIT-E2E- prefix"); return; }
        final java.util.List<String> uids = new java.util.ArrayList<>();
        for (Casualty c : repo.store.sorted()) if (c.uid.startsWith(prefix) && c.photos.size() < each) uids.add(c.uid);
        java.util.Collections.sort(uids);
        new Thread(() -> {
            final long start = SystemClock.uptimeMillis();
            java.util.concurrent.ExecutorService makers = java.util.concurrent.Executors.newFixedThreadPool(4);
            final java.util.concurrent.atomic.AtomicReference<String> refused = new java.util.concurrent.atomic.AtomicReference<>();
            int cards = 0, made = 0;
            try {
                for (final String uid : uids) {
                    final Casualty c = form(uid);
                    java.util.List<java.util.concurrent.Future<Photo>> jobs = new java.util.ArrayList<>();
                    for (int k = c.photos.size(); k < each; k++) jobs.add(makers.submit(() -> {
                        if (refused.get() != null) return null;
                        File f = new File(dir(), "fill-" + java.util.UUID.randomUUID() + ".jpg");
                        try {
                            noise(new java.util.Random(), f);
                            return repo.addPhoto(uid, f, System.currentTimeMillis());
                        } catch (AttachmentStore.Refused e) {
                            refused.compareAndSet(null, String.valueOf(e.why));
                            return null;
                        } finally { if (!f.delete()) Log.w(TAG, "could not delete " + f); }
                    }));
                    int before = c.photos.size();
                    for (java.util.concurrent.Future<Photo> j : jobs) { Photo p = j.get(); if (p != null) c.photos.add(p); }
                    if (c.photos.size() > before) {
                        java.util.concurrent.CountDownLatch saved = new java.util.concurrent.CountDownLatch(1);
                        MapView.getMapView().post(() -> {
                            try { repo.save(c, repo.snapshot(uid), false); }
                            catch (Exception e) { Log.e(TAG, "attfill could not save " + uid, e); }
                            finally { repo.releasePhotos(uid); saved.countDown(); }
                        });
                        saved.await();
                        cards++; made += c.photos.size() - before;
                        if (cards % 50 == 0) Log.i(TAG, "attfill at " + made + " photos, " + repo.photosUsed() + " bytes, " + (SystemClock.uptimeMillis() - start) / 1000 + " s");
                    }
                    if (refused.get() != null) break;
                }
                Log.i(TAG, "attfill done: " + made + " photos on " + cards + " cards in " + (SystemClock.uptimeMillis() - start) / 1000 + " s, refused=" + refused.get()
                        + ", " + repo.photosUsed() + " of " + PhotoLimit.bytes() + " bytes");
            } catch (Exception e) { Log.e(TAG, "attfill failed", e); }
            finally { makers.shutdown(); }
        }, "casualtykit-photo").start();
    }

    private void attOver(final String uid) {
        if (!isTest(uid)) { Log.i(TAG, "attover needs a CASKIT-E2E- card"); return; }
        final Casualty c = form(uid);
        new Thread(() -> {
            try {
                String before = repo.photoStats();
                File mine = new File(dir(), "over-mine.jpg"), theirs = new File(dir(), "over-theirs.jpg");
                noise(new java.util.Random(), mine);
                // As another device would send it: made smaller already, or it is dropped for another reason.
                noise(new java.util.Random(), theirs);
                byte[] ready = AttachmentStore.shrink(theirs, true).jpeg;
                try (OutputStream os = new FileOutputStream(theirs)) { os.write(ready); }
                long size = theirs.length();
                String added;
                try { added = "taken " + repo.addPhoto(uid, mine, System.currentTimeMillis()).size; }
                catch (AttachmentStore.Refused e) { added = "refused " + e.why; }
                if (!mine.delete()) Log.w(TAG, "could not delete " + mine);
                final String own = added;
                repo.takeInPhotos(uid, java.util.Collections.singletonList(theirs), t -> {
                    Log.i(TAG, "attover " + uid + " own photo: " + own + "; received " + size + " bytes: here=" + t.here + " waiting=" + t.waiting + " dropped=" + t.dropped
                            + " full=" + t.full + " noSpace=" + t.noSpace + " tooMany=" + t.tooMany);
                    MapView.getMapView().post(() -> {
                        repo.releasePhotos(uid);
                        c.notes = "TEST over the limit " + System.currentTimeMillis();
                        repo.save(c, repo.snapshot(uid), false);
                        Log.i(TAG, "attover " + uid + " card saved: " + c.notes.equals(repo.store.get(uid).notes) + ", photos " + repo.store.get(uid).photos.size());
                        Log.i(TAG, "attover before " + before);
                        Log.i(TAG, "attover after  " + repo.photoStats());
                    });
                });
            } catch (Exception e) { Log.e(TAG, "attover failed for " + uid, e); }
        }, "casualtykit-photo").start();
    }

    private void attBig(final String uid) {
        if (!isTest(uid)) { Log.i(TAG, "attbig needs a CASKIT-E2E- card"); return; }
        new Thread(() -> {
            File big = new File(dir(), "big.jpg"), raw = new File(dir(), "big-received.jpg");
            try {
                java.util.Random random = new java.util.Random();
                Bitmap b = Bitmap.createBitmap(8000, 6000, Bitmap.Config.RGB_565);
                Canvas canvas = new Canvas(b);
                Paint paint = new Paint();
                for (int k = 0; k < 20000; k++) {
                    paint.setColor(0xff000000 | random.nextInt(0x1000000));
                    int x = random.nextInt(8000), y = random.nextInt(6000);
                    canvas.drawRect(x, y, x + 20 + random.nextInt(200), y + 20 + random.nextInt(200), paint);
                }
                try (OutputStream os = new FileOutputStream(big)) { b.compress(Bitmap.CompressFormat.JPEG, 95, os); }
                b.recycle();
                long from = big.length(), t = SystemClock.uptimeMillis();
                try {
                    Photo p = repo.addPhoto(uid, big, System.currentTimeMillis());
                    Log.i(TAG, "attbig own 8000x6000 " + from + " bytes: " + p.width + "x" + p.height + " " + p.size + " bytes in " + (SystemClock.uptimeMillis() - t) + " ms");
                } catch (AttachmentStore.Refused e) { Log.i(TAG, "attbig own refused " + e.why); }
                try (InputStream is = new java.io.FileInputStream(big); OutputStream os = new FileOutputStream(raw)) {
                    byte[] buf = new byte[64 * 1024];
                    for (int n; (n = is.read(buf)) > 0; ) os.write(buf, 0, n);
                }
                repo.takeInPhotos(uid, java.util.Collections.singletonList(raw), r -> {
                    Log.i(TAG, "attbig received " + from + " bytes: here=" + r.here + " waiting=" + r.waiting + " dropped=" + r.dropped + " full=" + r.full);
                    MapView.getMapView().post(() -> repo.releasePhotos(uid));
                });
            } catch (Throwable e) { Log.e(TAG, "attbig failed", e); }
            finally { if (big.exists() && !big.delete()) Log.w(TAG, "could not delete " + big); }
        }, "casualtykit-photo").start();
    }

    /** After this command is done, as it takes away what heard it. */
    private static void reload() {
        final String me = "io.github.vipersq.casualtykit.atak";
        MapView.getMapView().post(() -> {
            com.atak.plugins.impl.AtakPluginRegistry all = com.atak.plugins.impl.AtakPluginRegistry.get();
            boolean off = all.unloadPlugin(me), on = all.loadPlugin(me);
            Log.i(TAG, "reload: stopped " + off + ", started " + on);
        });
    }

    private void atts() {
        Log.i(TAG, "atts " + repo.photoStats());
        for (Casualty c : repo.store.sorted()) for (Photo p : c.photos) Log.i(TAG, "atts card " + c.uid + " " + p.sha + " file=" + repo.hasPhoto(p.sha) + " cap=" + p.caption);
        for (Draft d : repo.drafts()) for (Photo p : d.shown().photos)
            Log.i(TAG, "atts draft " + d.uid + " " + p.sha + " file=" + repo.hasPhoto(p.sha) + " own=" + d.photos().contains(p.sha));
    }

    private void wipe(String prefix) throws Exception {
        if (prefix == null || !prefix.startsWith("CASKIT-") || prefix.length() < 11) { Log.i(TAG, "wipe needs a test prefix"); return; }
        java.util.List<String> uids = new java.util.ArrayList<>();
        for (Casualty c : repo.store.sorted()) uids.add(c.uid);
        for (Draft d : repo.drafts()) uids.add(d.uid);
        // Withdrawn and unread ones too, which the list does not have.
        for (String row : repo.storedHashes()) uids.add(row.substring(0, row.indexOf(' ')));
        for (String uid : uids) if (!uid.startsWith(prefix)) { Log.i(TAG, "wipe refused: there is a card that is not of this test"); return; }
        repo.removeEverything(n -> Log.i(TAG, "wipe done: " + n + " cards; " + repo.photoStats()));
    }

    // AT1: a card that carries att arrives through the normal receive path, as from a 0.8 device.
    private void attInject(String uid, Intent i, String cap) throws Exception {
        if (uid == null) { Log.i(TAG, "attinject needs uid"); return; }
        Card card = repo.snapshot(uid);
        byte[] fake = ("probe " + uid + " " + System.currentTimeMillis()).getBytes("UTF-8");
        String sha = hex(MessageDigest.getInstance("SHA-256").digest(fake));
        java.util.Map<String, String> a = Card.attrs("sha", sha, "size", "284113", "mime", "image/jpeg", "kind", "photo",
                "w", "1600", "h", "1200");
        if (cap != null) a.put("cap", cap);
        Entry e = card.add(PROBE_DEVICE, System.currentTimeMillis(), "att", a);
        // After the record: a card keeps no name for a device it has nothing from.
        card.callsign(PROBE_DEVICE, i.hasExtra("by") ? i.getStringExtra("by") : "PROBE-08");
        String xml = CardCot.toCot(card, System.currentTimeMillis(), Repo.STALE_MS);
        Log.i(TAG, "attinject " + uid + " record " + e.id() + " sha=" + sha + " event " + xml.length() + " chars");
        repo.onCotEvent(CotEvent.parse(xml), new Bundle());
    }

    private void attCheck(String uid) {
        if (uid == null) { Log.i(TAG, "attcheck needs uid"); return; }
        Card card = repo.snapshot(uid);
        int all = 0;
        for (Entry e : card.entries()) if ("att".equals(e.kind)) { all++; Log.i(TAG, "attcheck " + uid + " record " + e.id() + " sha=" + e.get("sha") + " cap=" + e.get("cap")); }
        Log.i(TAG, String.format(Locale.US, "attcheck %s att=%d live=%d state=%08x summary=%s", uid, all,
                card.live("att").size(), Digest.state(card), repo.summaryState(uid) == null ? "-" : String.format("%08x", repo.summaryState(uid))));
    }

    // AT2: the camera app through ATAK's activity, the result through ACTIVITY_FINISHED.
    private void camera() {
        Context ctx = MapView.getMapView().getContext();
        cameraOut = new File(dir(), "camera.jpg");
        if (cameraOut.exists() && !cameraOut.delete()) Log.w(TAG, "could not delete " + cameraOut);
        Uri uri = FileProviderHelper.fromFile(ctx, cameraOut);
        Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        i.putExtra(MediaStore.EXTRA_OUTPUT, uri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        Log.i(TAG, "camera uri " + uri + " resolves to " + i.resolveActivity(ctx.getPackageManager()));
        try {
            ((Activity) ctx).startActivityForResult(i, REQ_CAMERA);
            Log.i(TAG, "camera started");
        } catch (ActivityNotFoundException e) {
            Log.i(TAG, "camera: no camera app (" + e.getMessage() + ")");
        } catch (SecurityException e) {
            Log.i(TAG, "camera: refused, ATAK's camera permission is not granted (" + e.getMessage() + ")");
        }
    }

    private void pick() {
        Context ctx = MapView.getMapView().getContext();
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try {
            ((Activity) ctx).startActivityForResult(i, REQ_PICK);
            Log.i(TAG, "pick started");
        } catch (ActivityNotFoundException e) {
            Log.i(TAG, "pick: no app (" + e.getMessage() + ")");
        }
    }

    // AT10: the shrink pipeline of the plan, timed.
    private void shrink(File in) {
        try {
            long t0 = SystemClock.elapsedRealtime();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(in.getAbsolutePath(), o);
            int w0 = o.outWidth, h0 = o.outHeight;
            int orient = new ExifInterface(in.getAbsolutePath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            boolean hadGps = new ExifInterface(in.getAbsolutePath()).getLatLong(new float[2]);
            int sample = 1;
            while (Math.max(w0, h0) / (sample * 2) >= LONG_EDGE) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeFile(in.getAbsolutePath(), o);
            long tDecode = SystemClock.elapsedRealtime();
            float scale = Math.min(1f, LONG_EDGE / (float) Math.max(b.getWidth(), b.getHeight()));
            Matrix m = new Matrix();
            m.postScale(scale, scale);
            switch (orient) {
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_180: m.postRotate(180); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL: m.postScale(1, -1); break;
                case ExifInterface.ORIENTATION_TRANSPOSE: m.postRotate(90); m.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_90: m.postRotate(90); break;
                case ExifInterface.ORIENTATION_TRANSVERSE: m.postRotate(-90); m.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_270: m.postRotate(-90); break;
                default: break;
            }
            Bitmap out = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (out != b) b.recycle();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            out.compress(Bitmap.CompressFormat.JPEG, QUALITY, bytes);
            int w1 = out.getWidth(), h1 = out.getHeight();
            out.recycle();
            byte[] jpeg = bytes.toByteArray();
            String sha = hex(MessageDigest.getInstance("SHA-256").digest(jpeg));
            File dest = new File(dir(), sha + ".jpg");
            try (OutputStream os = new FileOutputStream(dest)) { os.write(jpeg); }
            long t1 = SystemClock.elapsedRealtime();
            ExifInterface ex = new ExifInterface(dest.getAbsolutePath());
            Log.i(TAG, String.format(Locale.US,
                    "shrink %s %dx%d %d bytes orient=%d gps=%b -> %s %dx%d %d bytes sample=%d decode=%d ms total=%d ms; output make=%s gps=%b datetime=%s",
                    in.getName(), w0, h0, in.length(), orient, hadGps, dest.getName(), w1, h1, jpeg.length, sample,
                    tDecode - t0, t1 - t0, ex.getAttribute(ExifInterface.TAG_MAKE), ex.getLatLong(new float[2]),
                    ex.getAttribute(ExifInterface.TAG_DATETIME)));
        } catch (Throwable e) {
            Log.e(TAG, "shrink failed for " + in, e);
        }
    }

    // AT13: a package with one JPEG to one contact, no Import Manager, zip deleted, our action after.
    private void mpSend(String to, String path) throws Exception {
        if (to == null) { Log.i(TAG, "mpsend needs to"); return; }
        File f = path != null ? new File(path) : testJpeg();
        MissionPackageManifest m = MissionPackageApi.CreateTempManifest("casualtykit-probe-" + System.currentTimeMillis(),
                false, true, ACTION_RECEIVED);
        m.addFile(f, null);
        boolean ok = MissionPackageApi.SendUIDs(MapView.getMapView().getContext(), m, (String) null, new String[] { to }, false);
        Log.i(TAG, "mpsend " + f.getName() + " " + f.length() + " bytes sha=" + sha(f) + " to " + to + " queued=" + ok);
    }

    private static File testJpeg() throws Exception {
        File f = new File(dir(), "probe-test.jpg");
        Bitmap b = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Color.rgb(40, 90, 60));
        Paint p = new Paint();
        p.setColor(Color.WHITE);
        p.setTextSize(120);
        c.drawText("CasualtyKit probe " + System.currentTimeMillis() % 100000, 80, 640, p);
        try (OutputStream os = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.JPEG, QUALITY, os); }
        b.recycle();
        return f;
    }

    private static String sha(File f) {
        try (InputStream is = new java.io.FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            for (int n; (n = is.read(buf)) > 0; ) md.update(buf, 0, n);
            return hex(md.digest());
        } catch (Exception e) { return "error " + e; }
    }

    private static String hex(byte[] d) {
        StringBuilder s = new StringBuilder();
        for (byte b : d) s.append(String.format("%02x", b));
        return s.toString();
    }
}
