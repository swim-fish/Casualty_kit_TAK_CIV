package io.github.vipersq.casualtykit.atak;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.atakmap.android.contact.Contact;
import com.atakmap.android.contact.ContactPresenceDropdown;
import com.atakmap.android.contact.Contacts;
import com.atakmap.android.ipc.AtakBroadcast;
import com.atakmap.android.maps.MapView;
import com.atakmap.android.missionpackage.MissionPackageMapComponent;
import com.atakmap.android.missionpackage.api.MissionPackageApi;
import com.atakmap.android.missionpackage.file.MissionPackageConfiguration;
import com.atakmap.android.missionpackage.file.MissionPackageContent;
import com.atakmap.android.missionpackage.file.MissionPackageManifest;
import com.atakmap.android.missionpackage.file.NameValuePair;
import com.atakmap.comms.CommsMapComponent;
import com.atakmap.comms.missionpackage.MPSendListener;
import com.atakmap.coremap.filesystem.FileSystemUtils;
import com.atakmap.coremap.io.IOProviderFactory;
import com.atakmap.coremap.log.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;


import io.github.vipersq.casualtykit.core.Photo;

/**
 * Sends the photos of a card to contacts the user picks, and takes in photos sent here. They travel
 * as a Mission Package ATAK unpacks without its Import Manager and then hands to {@link #RECEIVED}.
 * The card is not in it: it travels as usual, and says which photos it has.
 *
 * <p>The package is handed to ATAK's file transfer directly, not through MissionPackageApi, which
 * keeps a copy on the sender that nothing deletes. Here there is one file, in the photo store, and
 * it goes once every contact has it or did not get it. There as long as the plugin runs, also with
 * the pane closed.
 */
final class PhotoTransfer {
    private static final String TAG = "CasualtyKit";
    /** Broadcast by the receiving ATAK once it unpacked a package of ours. Part of what is sent: do not change. */
    static final String RECEIVED = "io.github.vipersq.casualtykit.ATTACHMENTS_RECEIVED";
    /** Broadcast by ATAK's contact list with the contacts picked. */
    static final String SEND_TO = "io.github.vipersq.casualtykit.SEND_PHOTOS_TO";
    /** The package names its card here. */
    static final String PARAM_CARD = "casualtykitCard";
    private static final String EXTRA_CARD = "casualtykitCard", EXTRA_LABEL = "casualtykitLabel", EXTRA_PHOTOS = "casualtykitPhotos";
    /** Files looked at in one package; a card has ten photos, or some more when two devices added some. */
    static final int MAX_FILES = 50;

    private final Repo repo;
    private final Context plugin;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService thread = Executors.newSingleThreadExecutor(r -> new Thread(r, "casualtykit-photo-send"));
    private volatile boolean disposed;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try {
                if (SEND_TO.equals(i.getAction())) {
                    String[] to = i.getStringArrayExtra("sendTo"), photos = i.getStringArrayExtra(EXTRA_PHOTOS);
                    if (to != null && photos != null) send(i.getStringExtra(EXTRA_CARD), i.getStringExtra(EXTRA_LABEL), Arrays.asList(photos), to);
                } else if (RECEIVED.equals(i.getAction())) {
                    MissionPackageManifest m = i.getParcelableExtra(MissionPackageApi.INTENT_EXTRA_MISSIONPACKAGEMANIFEST);
                    if (m != null) received(m, i.getStringExtra(MissionPackageApi.INTENT_EXTRA_SENDERCALLSIGN));
                }
            } catch (RuntimeException e) {
                Log.e(TAG, "could not handle " + i.getAction(), e);
            }
        }
    };

    PhotoTransfer(Repo repo, Context plugin) {
        this.repo = repo;
        this.plugin = plugin;
        AtakBroadcast.DocumentedIntentFilter f = new AtakBroadcast.DocumentedIntentFilter();
        f.addAction(SEND_TO, "The contacts to send the photos of a casualty card to were picked");
        f.addAction(RECEIVED, "Photos of a casualty card were received");
        AtakBroadcast.getInstance().registerReceiver(receiver, f);
    }

    void dispose() {
        disposed = true;
        AtakBroadcast.getInstance().unregisterReceiver(receiver);
        // A package still on its way is deleted at the next start.
        thread.shutdown();
    }

    // ------------------------------------------------------------------ sending

    /** Opens ATAK's contact list for these photos of a card. False when file sharing is off in ATAK, which then says so. */
    boolean choose(String card, String label, List<String> shas) {
        MissionPackageMapComponent mp = MissionPackageMapComponent.getInstance();
        if (mp == null || !mp.checkFileSharingEnabled()) return false;
        AtakBroadcast.getInstance().sendBroadcast(new Intent(ContactPresenceDropdown.SEND_LIST)
                .putExtra("sendCallback", SEND_TO).putExtra("disableBroadcast", true)
                .putExtra(EXTRA_CARD, card).putExtra(EXTRA_LABEL, label).putExtra(EXTRA_PHOTOS, shas.toArray(new String[0])));
        return true;
    }

    /** Packs these photos and sends them to these contacts; what came of it is shown when all are done. */
    void send(final String card, final String label, final List<String> shas, final String[] to) {
        run(() -> {
            File zip = null;
            try {
                String name = "casualtykit-photos-" + UUID.randomUUID().toString().substring(0, 8);
                zip = repo.packPhotos(name + ".zip", manifest(name, card, shas), shas);
                say(R.string.photo_sending, label);
                CommsMapComponent.getInstance().sendMissionPackage(to, zip, zip.getName(), name, new Progress(zip, label, to));
                Log.i(TAG, "sending " + shas.size() + " photos of " + card + " to " + to.length + " contacts, " + zip.length() + " bytes");
            } catch (Exception | OutOfMemoryError e) {
                // Among others: none of the contacts is there any more.
                Log.e(TAG, "could not send the photos of " + card, e);
                if (zip != null) repo.dropPacked(zip);
                say(R.string.photo_send_failed, label);
            }
        });
    }

    /** Deletes the package once ATAK is done with every contact, and says who has the photos. */
    final class Progress implements MPSendListener {
        private final File zip;
        private final String label;
        private final Set<String> waiting = new TreeSet<>(), got = new TreeSet<>(), not = new TreeSet<>();
        private boolean done;

        Progress(File zip, String label, String[] to) { this.zip = zip; this.label = label; waiting.addAll(Arrays.asList(to)); }

        /** ATAK leaves out contacts that are gone. */
        @Override public synchronized void mpSendRecipients(String[] to) {
            Set<String> there = new TreeSet<>(Arrays.asList(to));
            for (String uid : waiting) if (!there.contains(uid)) not.add(uid);
            waiting.retainAll(there);
            doneWhenAllAre();
        }
        @Override public void mpAckReceived(String uid, String detail, long bytes) { finished(uid, true, detail); }
        @Override public void mpSendFailed(String uid, String detail, long bytes) { finished(uid, false, detail); }
        @Override public void mpSendInProgress(String uid) { }
        @Override public void mpUploadProgress(String uid, UploadStatus status, String detail, long bytes) {
            // Each contact it was for is reported as failed after that.
            if (status == UploadStatus.FAILED) Log.w(TAG, "could not upload the photos: " + detail);
        }

        private synchronized void finished(String uid, boolean ok, String detail) {
            if (uid == null || !waiting.remove(uid)) return;
            (ok ? got : not).add(uid);
            if (!ok) Log.w(TAG, "photos not received by " + uid + ": " + detail);
            doneWhenAllAre();
        }

        private void doneWhenAllAre() {
            if (done || !waiting.isEmpty()) return;
            done = true;
            Log.i(TAG, "photos received by " + got.size() + " contacts, not by " + not.size());
            repo.dropPacked(zip);
            if (!got.isEmpty()) say(R.string.photo_sent, label, names(got));
            if (!not.isEmpty()) say(R.string.photo_not_sent, label, names(not));
        }
    }

    private static String names(Set<String> uids) {
        StringBuilder s = new StringBuilder();
        for (String uid : uids) {
            Contact c = Contacts.getInstance().getContactByUuid(uid);
            s.append(s.length() == 0 ? "" : ", ").append(c == null ? uid : c.getName());
        }
        return s.toString();
    }

    /** Not imported by ATAK, and its zip deleted, on the receiving device. */
    static String manifest(String name, String card, List<String> shas) {
        StringBuilder s = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<MissionPackageManifest version=\"2\">\n  <Configuration>\n");
        String[][] params = { { MissionPackageConfiguration.PARAMETER_UID, UUID.randomUUID().toString() }, { MissionPackageConfiguration.PARAMETER_NAME, name },
                { MissionPackageConfiguration.PARAMETER_OnReceiveImport, "false" }, { MissionPackageConfiguration.PARAMETER_OnReceiveDelete, "true" },
                { MissionPackageConfiguration.PARAMETER_OnReceiveAction, RECEIVED }, { PARAM_CARD, card } };
        for (String[] p : params) s.append("    <Parameter name=\"").append(p[0]).append("\" value=\"").append(android.text.TextUtils.htmlEncode(p[1])).append("\"/>\n");
        s.append("  </Configuration>\n  <Contents>\n");
        for (String sha : shas) s.append("    <Content ignore=\"false\" zipEntry=\"").append(AttachmentStore.name(sha)).append("\"/>\n");
        return s.append("  </Contents>\n</MissionPackageManifest>\n").toString();
    }

    // ------------------------------------------------------------------ receiving

    /** What became of the photos of one package. */
    static final class Taken {
        /** On a card or draft here; for a card that is not here yet; and not kept: no photo, or one taken off its card. */
        int here, waiting, dropped;
        /** Not kept either: over the limit on photos, too little free space, and too many that wait for a card. */
        int full, noSpace, tooMany;
    }

    private void received(MissionPackageManifest m, final String from) {
        NameValuePair p = m.getConfiguration().getParameter(PARAM_CARD);
        final String card = p == null || p.getValue() == null ? "" : p.getValue();
        final List<File> files = unpacked(m, FileSystemUtils.getItem("tools/datapackage/files"));
        repo.takeInPhotos(card, files, t -> {
            Log.i(TAG, "photos received for " + card + ": " + t.here + " here, " + t.waiting + " waiting for their card, " + t.dropped + " not kept, " + (t.full + t.noSpace + t.tooMany) + " without room");
            String who = from == null ? "" : from;
            if (t.here > 0) sayMany(R.plurals.photo_received, t.here, who);
            if (t.waiting > 0) sayMany(R.plurals.photo_received_early, t.waiting, who);
            if (t.full > 0) sayMany(R.plurals.photo_received_full, t.full, who);
            if (t.noSpace > 0) sayMany(R.plurals.photo_received_no_space, t.noSpace, who);
            if (t.tooMany > 0) sayMany(R.plurals.photo_received_too_many, t.tooMany, who);
            if (t.here + t.waiting + t.full + t.noSpace + t.tooMany == 0) say(R.string.photo_received_none, who);
        });
    }

    /**
     * The files ATAK unpacked from a package. They are deleted afterwards and anyone can send one, so
     * only what is really in this package's own folder in {@code root} counts, not files of another.
     */
    static List<File> unpacked(MissionPackageManifest m, File root) {
        List<File> out = new ArrayList<>();
        File own;
        try {
            own = new File(root, String.valueOf(m.getUID())).getCanonicalFile();
            if (!root.getCanonicalFile().equals(own.getParentFile())) { Log.w(TAG, "left alone: a package whose id is no name of a folder"); return out; }
        } catch (IOException e) {
            Log.w(TAG, "could not look at the folder of a package", e);
            return out;
        }
        for (MissionPackageContent c : m.getFiles()) {
            NameValuePair p = c.getParameter(MissionPackageContent.PARAMETER_LOCALPATH);
            if (p == null || p.getValue() == null) continue;
            try {
                File f = new File(p.getValue()).getCanonicalFile();
                if (!f.getPath().startsWith(own.getPath() + File.separator)) { Log.w(TAG, "left alone: a file of a package that is not where it belongs"); continue; }
                if (IOProviderFactory.exists(f) && !IOProviderFactory.isDirectory(f)) out.add(f);
            } catch (IOException e) {
                Log.w(TAG, "could not look at a file of a package", e);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ messages

    private void say(final int id, final Object... args) { ui.post(() -> show(res().getString(id, args))); }
    private void sayMany(final int id, final int n, final String who) { ui.post(() -> show(res().getQuantityString(id, n, n, who))); }
    private Resources res() { return Lang.resources(plugin); }

    private void show(String text) {
        MapView mv = MapView.getMapView();
        if (!disposed && mv != null) Toast.makeText(mv.getContext(), text, Toast.LENGTH_LONG).show();
    }

    private void run(Runnable r) {
        try { thread.execute(r); } catch (RejectedExecutionException ignored) { }
    }
}
