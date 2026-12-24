package io.github.vipersq.casualtykit.atak;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import com.atakmap.android.contact.Contact;
import com.atakmap.android.contact.ContactPresenceDropdown;
import com.atakmap.android.contact.Contacts;
import com.atakmap.android.contact.IndividualContact;
import com.atakmap.android.cot.CotMapComponent;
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
import com.atakmap.coremap.cot.event.CotEvent;
import com.atakmap.coremap.filesystem.FileSystemUtils;
import com.atakmap.coremap.io.IOProviderFactory;
import com.atakmap.coremap.log.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import io.github.vipersq.casualtykit.core.PhotoDelivery;
import io.github.vipersq.casualtykit.core.PhotoReceipt;

/**
 * Sends the photos of a card to contacts the user picks, and takes in photos sent here. They travel
 * as a Mission Package ATAK unpacks without its Import Manager and then hands to {@link #RECEIVED}.
 * The card is not in it: it travels as usual, and says which photos it has.
 *
 * <p>The package is handed to ATAK's file transfer directly, not through MissionPackageApi, which
 * keeps a copy on the sender that nothing deletes. Here there is one file, in the photo store, and
 * it goes once every contact has it or did not get it. There as long as the plugin runs, also with
 * the pane closed.
 *
 * <p>ATAK says when a contact fetched the package, not whether its photos were kept. The plugin there
 * says that with a {@link PhotoReceipt}, to this device only.
 */
final class PhotoTransfer {
    private static final String TAG = "CasualtyKit";
    /** Broadcast by the receiving ATAK once it unpacked a package of ours. Part of what is sent: do not change. */
    static final String RECEIVED = "io.github.vipersq.casualtykit.ATTACHMENTS_RECEIVED";
    /** Broadcast by ATAK's contact list with the contacts picked. */
    static final String SEND_TO = "io.github.vipersq.casualtykit.SEND_PHOTOS_TO";
    /** The package names its card here. */
    static final String PARAM_CARD = "casualtykitCard";
    /** And here the device that sent it, which the {@link PhotoReceipt} goes to: ATAK hands on its callsign only. */
    static final String PARAM_SENDER = "casualtykitSender";
    private static final String EXTRA_CARD = "casualtykitCard", EXTRA_LABEL = "casualtykitLabel", EXTRA_PHOTOS = "casualtykitPhotos";
    /** Files looked at in one package; a card has ten photos, or some more when two devices added some. */
    static final int MAX_FILES = PhotoReceipt.MAX_PHOTOS;
    /** Receipts are for now: a server need not keep one longer. */
    private static final long RECEIPT_STALE_MS = 60_000;
    /** Packages answers are still taken for; the oldest is let go beyond it. */
    private static final int MAX_SENT = 50;

    private final Repo repo;
    private final Context plugin;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService thread = Executors.newSingleThreadExecutor(r -> new Thread(r, "casualtykit-photo-send"));
    private volatile boolean disposed;
    /** What was sent and may still be answered, by the id of the package, oldest first. */
    private final Map<String, Progress> sent = new LinkedHashMap<>();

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
        ui.removeCallbacksAndMessages(null);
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
            String id = UUID.randomUUID().toString();
            try {
                String name = "casualtykit-photos-" + UUID.randomUUID().toString().substring(0, 8);
                zip = repo.packPhotos(name + ".zip", manifest(id, name, card, MapView.getDeviceUid(), shas), shas);
                say(R.string.photo_sending, label);
                CommsMapComponent.getInstance().sendMissionPackage(to, zip, zip.getName(), name, new Progress(zip, label, new PhotoDelivery(id, shas.size(), Arrays.asList(to), SystemClock.elapsedRealtime())));
                Log.i(TAG, "sending " + shas.size() + " photos of " + card + " to " + to.length + " contacts, " + zip.length() + " bytes");
            } catch (Exception | OutOfMemoryError e) {
                // Among others: none of the contacts is there any more.
                Log.e(TAG, "could not send the photos of " + card, e);
                synchronized (sent) { sent.remove(id); }
                if (zip != null) repo.dropPacked(zip);
                say(R.string.photo_send_failed, label);
            }
        });
    }

    /** Deletes the package once ATAK is done with every contact, and says what became of the photos. */
    final class Progress implements MPSendListener {
        private final File zip;
        private final String label;
        private final PhotoDelivery delivery;
        private boolean dropped;

        Progress(File zip, String label, PhotoDelivery delivery) {
            this.zip = zip;
            this.label = label;
            this.delivery = delivery;
            // From here on: a receipt can come before ATAK says that the package was delivered.
            synchronized (sent) {
                long now = SystemClock.elapsedRealtime();
                for (Iterator<Progress> i = sent.values().iterator(); i.hasNext(); ) if (i.next().delivery.over(now)) i.remove();
                sent.put(delivery.id, this);
                if (sent.size() > MAX_SENT) sent.remove(sent.keySet().iterator().next());
            }
            ui.postDelayed(this::changed, PhotoDelivery.ANSWER_MS + 100);
            ui.postDelayed(this::changed, PhotoDelivery.SEND_MS + 100);
        }

        /** ATAK leaves out contacts that are gone. */
        @Override public void mpSendRecipients(String[] to) {
            delivery.onlyTo(Arrays.asList(to), SystemClock.elapsedRealtime());
            changed();
        }
        @Override public void mpAckReceived(String uid, String detail, long bytes) {
            if (!delivery.ended(uid, true, SystemClock.elapsedRealtime())) return;
            Log.i(TAG, "photos delivered to " + uid);
            ui.postDelayed(this::changed, PhotoDelivery.ANSWER_MS + 100);
            changed();
        }
        @Override public void mpSendFailed(String uid, String detail, long bytes) {
            if (!delivery.ended(uid, false, SystemClock.elapsedRealtime())) return;
            Log.w(TAG, "photos not delivered to " + uid + ": " + detail);
            changed();
        }
        @Override public void mpSendInProgress(String uid) { }
        @Override public void mpUploadProgress(String uid, UploadStatus status, String detail, long bytes) {
            // Each contact it was for is reported as failed after that.
            if (status == UploadStatus.FAILED) Log.w(TAG, "could not upload the photos: " + detail);
        }

        private synchronized void changed() {
            if (!dropped && delivery.sent()) { dropped = true; repo.dropPacked(zip); }
            for (PhotoDelivery.Word w : delivery.toTell(SystemClock.elapsedRealtime())) {
                PhotoReceipt r = w.receipt;
                Log.i(TAG, "photos " + delivery.id + ": " + w.state + " for " + w.contacts.size() + " contacts" + (r == null ? ""
                        : ", kept " + r.kept + ", waiting " + r.waiting + ", full " + r.full + ", no space " + r.noSpace + ", too many " + r.tooMany + ", unusable " + r.unusable + " of " + delivery.photos));
                ui.post(() -> tell(label, delivery.photos, w));
            }
        }
    }

    /** Takes a receipt off the network; it counts only for a package sent from here, from a contact it was sent to. */
    void receipt(CotEvent ev) {
        PhotoReceipt r = PhotoReceipt.fromCot(ev.toString());
        Progress p;
        synchronized (sent) { p = r == null ? null : sent.get(r.packageId); }
        if (p == null || !p.delivery.answer(r)) { Log.d(TAG, "left alone: a receipt for photos that is not for this device, or came before"); return; }
        p.changed();
    }

    /** Android cuts a message after two lines, so each outcome is one of its own and comes before the names. */
    private void tell(String label, int photos, PhotoDelivery.Word w) {
        String who = names(w.contacts);
        PhotoReceipt r = w.receipt;
        if (w.state == PhotoDelivery.State.FAILED) show(res().getString(R.string.photo_not_sent, label, who));
        else if (w.state == PhotoDelivery.State.SENDING) show(res().getString(R.string.photo_no_word, label, who));
        else if (r == null) show(res().getString(R.string.photo_no_answer, label, who));
        else if (r.kept == photos) show(res().getString(R.string.photo_sent, label, who));
        else {
            int[] n = { r.full, r.noSpace, r.tooMany, r.unusable, photos - r.total(), r.waiting, r.kept };
            int[] ids = { R.plurals.photo_there_full, R.plurals.photo_there_no_space, R.plurals.photo_there_too_many, R.plurals.photo_there_unusable,
                    R.plurals.photo_there_missing, R.plurals.photo_there_waiting, R.plurals.photo_there_kept };
            for (int i = 0; i < n.length; i++) if (n[i] > 0) show(res().getQuantityString(ids[i], n[i], n[i], label, who));
        }
    }

    private static String names(Collection<String> uids) {
        StringBuilder s = new StringBuilder();
        for (String uid : uids) {
            Contact c = Contacts.getInstance().getContactByUuid(uid);
            s.append(s.length() == 0 ? "" : ", ").append(c == null ? uid : c.getName());
        }
        return s.toString();
    }

    /** Not imported by ATAK, and its zip deleted, on the receiving device. */
    static String manifest(String id, String name, String card, String sender, List<String> shas) {
        StringBuilder s = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<MissionPackageManifest version=\"2\">\n  <Configuration>\n");
        String[][] params = { { MissionPackageConfiguration.PARAMETER_UID, id }, { MissionPackageConfiguration.PARAMETER_NAME, name },
                { MissionPackageConfiguration.PARAMETER_OnReceiveImport, "false" }, { MissionPackageConfiguration.PARAMETER_OnReceiveDelete, "true" },
                { MissionPackageConfiguration.PARAMETER_OnReceiveAction, RECEIVED }, { PARAM_CARD, card }, { PARAM_SENDER, sender } };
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
        final String card = value(m, PARAM_CARD), sender = value(m, PARAM_SENDER), id = m.getUID();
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
            ui.post(() -> answer(sender, new PhotoReceipt(id, MapView.getDeviceUid(), t.here, t.waiting, t.full, t.noSpace, t.tooMany, t.dropped)));
        });
    }

    private static String value(MissionPackageManifest m, String name) {
        NameValuePair p = m.getConfiguration().getParameter(name);
        return p == null || p.getValue() == null ? "" : p.getValue();
    }

    /** Tells the device the photos came from, and no other, what became of them. The package says which that is, so it must be a single contact here. */
    private void answer(String sender, PhotoReceipt r) {
        try {
            Contact c = disposed || sender.isEmpty() ? null : Contacts.getInstance().getContactByUuid(sender);
            if (!(c instanceof IndividualContact) || !PhotoReceipt.isPackageId(r.packageId)) { Log.i(TAG, "no receipt for photos: their sender is not a contact here"); return; }
            CotMapComponent.getExternalDispatcher().dispatchToContact(CotEvent.parse(r.toCot(System.currentTimeMillis(), RECEIPT_STALE_MS)), c);
            Log.i(TAG, "receipt for photos sent: " + r.kept + " kept, " + r.waiting + " waiting, " + (r.total() - r.kept - r.waiting) + " not kept");
        } catch (Exception e) {
            Log.w(TAG, "could not send a receipt for photos", e);
        }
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
