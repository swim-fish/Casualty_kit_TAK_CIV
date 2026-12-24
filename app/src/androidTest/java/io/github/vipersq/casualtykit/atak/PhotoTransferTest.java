package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.graphics.Bitmap;

import com.atakmap.android.ipc.AtakBroadcast;
import com.atakmap.android.maps.MapView;
import com.atakmap.android.missionpackage.api.MissionPackageApi;
import com.atakmap.android.missionpackage.file.MissionPackageConfiguration;
import com.atakmap.android.missionpackage.file.MissionPackageContent;
import com.atakmap.android.missionpackage.file.MissionPackageExtractorFactory;
import com.atakmap.android.missionpackage.file.MissionPackageManifest;
import com.atakmap.comms.missionpackage.MPSendListener;
import com.atakmap.coremap.filesystem.FileSystemUtils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.Set;

import io.github.vipersq.casualtykit.core.Photo;
import io.github.vipersq.casualtykit.core.PhotoDelivery;
import io.github.vipersq.casualtykit.core.PhotoReceipt;
import io.github.vipersq.casualtykit.core.crdt.Card;

/**
 * Photos sent and received on one device: a package made as for sending is unpacked by ATAK's own
 * code and handed to the running plugin as ATAK does after a download. The way between two devices is
 * not here.
 */
@RunWith(InPlugin.class)
public class PhotoTransferTest {
    private static final String A = Live.PREFIX + "SEND-A", B = Live.PREFIX + "SEND-B", ROSTER = "TSTSN01";
    private File dir;
    private final Set<String> needed = new HashSet<>();
    /** The sending device. */
    private AttachmentStore sender;

    @Before public void cards() throws Exception {
        Live.begin();
        dir = InAtak.emptyFolder("photo-send");
        sender = new AttachmentStore(new File(dir, "attachments"), () -> needed, () -> 800_000_000);
        Live.newCard(A, ROSTER, c -> { });
    }

    @After public void clean() throws Exception {
        Live.photosTake(-1);
        try { Live.end(); } finally { InAtak.delete(dir); }
        assertEquals("nothing of a test waits here", Collections.emptyList(), Live.inPhotoFolder("incoming"));
    }

    private static byte[] picture(int colour) {
        Bitmap b = Bitmap.createBitmap(90, 60, Bitmap.Config.ARGB_8888);
        b.eraseColor(colour);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 95, out);
        b.recycle();
        return out.toByteArray();
    }

    private File file(String name, byte[] data) throws Exception {
        File f = new File(dir, name);
        try (OutputStream os = new FileOutputStream(f)) { os.write(data); }
        return f;
    }

    private Photo theirs(int colour) throws Exception {
        Photo p = sender.add(A, file("in.png", picture(colour)), 1000);
        // A test that ran before may have left the file here: these pictures are always the same.
        assertFalse(Live.hasPhoto(p.sha));
        return p;
    }

    private static Live.Change with(Photo... ps) { return c -> c.photos.addAll(Arrays.asList(ps)); }
    private static void received(Live.Change change) throws Exception { Live.receive(Live.edited(Live.card(A), "TEST-DEVICE-B", "MEDIC-B", change)); }

    private static final String PACKAGE = "0f8fad5b-d9cb-469f-a165-70867728950e", OTHER = "7c9e6679-7425-40de-944b-e07fc1f90ae7";
    /** The device the packages say they are from; no contact here, so no receipt goes out. */
    private static final String from = "TEST-DEVICE-B";

    /** ATAK's part on the receiving device; returns the folder it unpacked to. */
    private File arrive(String card, Photo... ps) throws Exception {
        List<String> shas = new ArrayList<>();
        for (Photo p : ps) shas.add(p.sha);
        return arrive(sender.pack("test.zip", PhotoTransfer.manifest(UUID.randomUUID().toString(), "casualtykit-photos-test", card, from, shas), shas));
    }

    private File arrive(File zip) throws Exception {
        MissionPackageManifest m = MissionPackageExtractorFactory.Extract(MapView.getMapView().getContext(), zip, FileSystemUtils.getRoot(), false);
        assertTrue(m.isValid());
        assertEquals("not imported, zip deleted", MissionPackageConfiguration.ImportInstructions.NoImportDelete, m.getConfiguration().getImportInstructions());
        assertEquals(PhotoTransfer.RECEIVED, m.getConfiguration().getParameter(MissionPackageConfiguration.PARAMETER_OnReceiveAction).getValue());
        hand(m);
        return new File(FileSystemUtils.getItem("tools/datapackage/files"), m.getUID());
    }

    private static void hand(MissionPackageManifest m) {
        AtakBroadcast.getInstance().sendBroadcast(new Intent(PhotoTransfer.RECEIVED)
                .putExtra(MissionPackageApi.INTENT_EXTRA_MISSIONPACKAGEMANIFEST, m).putExtra(MissionPackageApi.INTENT_EXTRA_SENDERCALLSIGN, "MEDIC-B"));
    }

    private static void gone(File unpacked) throws Exception { InAtak.waitFor("ATAK's copy is gone", 10, () -> !unpacked.exists()); }

    @Test public void photosOfACardHereAreShownAndAtaksCopyGoes() throws Exception {
        Photo one = theirs(0xff112233), two = theirs(0xff223344);
        received(with(one, two));
        Live.openCard(A, ROSTER);
        Live.waitPart(R.string.photo_not_here);
        File at = arrive(A, one, two);
        InAtak.waitFor("both are here", 10, () -> Live.hasPhoto(one.sha) && Live.hasPhoto(two.sha));
        InAtak.waitFor("both are shown", 10, () -> Live.photoImages() == 2);
        assertFalse(Live.shows(Live.has(InAtak.texts(R.string.photo_not_here))));
        gone(at);
        assertTrue(Live.keepsPhoto(one.sha));
        assertTrue(Live.canPress(R.string.photo_send));
    }

    @Test public void photosThatComeFirstWaitForTheirCard() throws Exception {
        Photo p = theirs(0xff334455);
        gone(arrive(A, p));
        InAtak.waitFor("it waits", 10, () -> !Live.inPhotoFolder("incoming").isEmpty());
        assertEquals(Collections.singletonList(p.sha + ".jpg"), Live.inPhotoFolder("incoming"));
        assertFalse(Live.hasPhoto(p.sha));
        received(with(p));
        InAtak.waitFor("it is with its card", 10, () -> Live.hasPhoto(p.sha) && Live.inPhotoFolder("incoming").isEmpty());
    }

    @Test public void aPhotoTakenOffItsCardDoesNotComeBack() throws Exception {
        Photo removed = theirs(0xff445566), late = theirs(0xff556677);
        received(with(removed, late));
        received(c -> c.photos.removeIf(x -> x.sha.equals(removed.sha)));
        gone(arrive(A, removed));
        assertFalse(Live.hasPhoto(removed.sha));
        Card voided = Live.card(A);
        voided.voidCard("TEST-DEVICE-B", System.currentTimeMillis(), "withdrawn");
        Live.receive(voided);
        gone(arrive(A, late));
        assertFalse("the card was withdrawn", Live.hasPhoto(late.sha));
        assertEquals(Collections.emptyList(), Live.inPhotoFolder("incoming"));
    }

    @Test public void onlyPhotosAreTakenAndOnlyFromWhereAtakPutsThem() throws Exception {
        Photo p = theirs(0xff667788);
        received(with(p));
        File text = file("note.txt", "no photo".getBytes("UTF-8")), png = file("p.png", picture(0xff010203));
        File base = InAtak.emptyFolder("photo-send-unpacked");
        // Not under the folder ATAK unpacks to: left where it is.
        MissionPackageManifest m = new MissionPackageManifest("casualtykit-photos-test", base.getPath());
        for (File f : new File[] { text, png, sender.file(p.sha) }) m.addFile(f, null);
        for (MissionPackageContent c : m.getFiles()) assertTrue(new File(c.getParameter(MissionPackageContent.PARAMETER_LOCALPATH).getValue()).exists());
        hand(m);
        InAtak.instrumentation().waitForIdleSync();
        assertTrue(text.exists() && png.exists() && sender.has(p.sha));
        assertFalse(Live.hasPhoto(p.sha));
        InAtak.delete(base);
        // Nor what another package brought.
        File root = new File(dir, "files"), mine = new File(root, m.getUID()), other = new File(root, "other");
        assertTrue(mine.mkdirs() && other.mkdirs());
        File good = new File(mine, "a.jpg"), theirs = new File(other, "b.jpg");
        for (File f : new File[] { good, theirs }) try (OutputStream os = new FileOutputStream(f)) { os.write(1); }
        MissionPackageManifest n = new MissionPackageManifest("n", m.getUID(), root.getPath());
        for (File f : new File[] { good, theirs, new File(mine, "../other/b.jpg") }) n.addFile(f, null);
        assertEquals(Collections.singletonList(good.getCanonicalFile()), PhotoTransfer.unpacked(n, root));
        assertEquals("the folder itself", Collections.emptyList(), PhotoTransfer.unpacked(new MissionPackageManifest("n", "..", root.getPath()), root));
        assertEquals("no JPEG", null, AttachmentStore.check(text));
        assertEquals("no JPEG", null, AttachmentStore.check(png));
        assertEquals("cut short", null, AttachmentStore.check(file("cut.jpg", Arrays.copyOf(sender.read(p.sha), 20))));
        assertEquals("too large", null, AttachmentStore.check(file("large.jpg", Arrays.copyOf(sender.read(p.sha), (int) AttachmentStore.MAX_RECEIVED + 1))));
        assertEquals(p.sha, AttachmentStore.check(sender.file(p.sha)));
    }

    @Test public void thePackageHoldsTheFilesAsTheyAreAndGoes() throws Exception {
        Photo p = theirs(0xff778899);
        List<String> one = Collections.singletonList(p.sha);
        File zip = sender.pack("test.zip", PhotoTransfer.manifest(PACKAGE, "n", "a\"<&'b", "d\"<&'e", one), one);
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip)) {
            assertEquals(2, z.size());
            byte[] in = new byte[(int) p.size];
            new java.io.DataInputStream(z.getInputStream(z.getEntry(p.sha + ".jpg"))).readFully(in);
            assertArrayEquals(sender.read(p.sha), in);
        }
        assertEquals("a\"<&'b", MissionPackageExtractorFactory.getManifest(zip).getConfiguration().getParameter(PhotoTransfer.PARAM_CARD).getValue());
        assertEquals("d\"<&'e", MissionPackageExtractorFactory.getManifest(zip).getConfiguration().getParameter(PhotoTransfer.PARAM_SENDER).getValue());
        assertEquals(PACKAGE, MissionPackageExtractorFactory.getManifest(zip).getUID());
        sender.dropPacked(zip);
        assertFalse(zip.exists());
        // To a contact that is not there: said, and nothing is left.
        Photo here = Live.addPhoto(A, file("in.png", picture(0xff8899aa)));
        Live.sendPhotos(A, Collections.singletonList(here.sha), "TEST-NOBODY");
        Live.said(InAtak.texts(R.string.photo_send_failed, "TEST"));
        assertEquals(Collections.emptyList(), Live.inPhotoFolder("outgoing"));
        Live.releasePhotos(A);
    }

    @Test public void thePackageGoesOnceEveryContactIsDone() throws Exception {
        File one = Live.packedPhotos("one.zip"), two = Live.packedPhotos("two.zip");
        MPSendListener some = Live.sending(one, PACKAGE, 2, "TEST-ONE", "TEST-X", "TEST-Y", "TEST-Z");
        some.mpSendRecipients(new String[] { "TEST-X", "TEST-Y" });
        some.mpAckReceived("TEST-X", null, 10);
        assertTrue("one is still to come", one.exists());
        some.mpSendFailed("TEST-Y", "made up", 0);
        assertFalse(one.exists());
        assertFalse("delivered is not kept", Live.hasSaid("TEST-ONE"));
        Live.receive(receipt("TEST-X", 2, 0, 0, 0, 0, 0));
        Live.said(InAtak.texts(R.string.photo_sent, "TEST-ONE", "TEST-X"));
        Live.said(InAtak.texts(R.string.photo_not_sent, "TEST-ONE", "TEST-Y, TEST-Z"));
        Live.sending(two, OTHER, 2, "TEST-TWO", "TEST-X").mpSendRecipients(new String[0]);
        assertFalse("nobody was there any more", two.exists());
        Live.said(InAtak.texts(R.string.photo_not_sent, "TEST-TWO", "TEST-X"));
    }

    private static String receipt(String from, int kept, int waiting, int full, int noSpace, int tooMany, int unusable) throws Exception {
        return new PhotoReceipt(PACKAGE, from, kept, waiting, full, noSpace, tooMany, unusable).toCot(System.currentTimeMillis(), 60_000);
    }

    /** The sender hears each outcome as it was, with the reason. */
    @Test public void theSenderHearsWhatBecameOfThePhotos() throws Exception {
        int[][] counts = { { 0, 4, 0, 0, 0, 0 }, { 0, 0, 4, 0, 0, 0 }, { 1, 0, 0, 3, 0, 0 }, { 0, 0, 0, 0, 4, 0 }, { 0, 0, 0, 0, 0, 4 }, { 2, 0, 0, 0, 0, 0 } };
        String[][] says = { { "4 photos wait for their card", "4 張照片等待傷患卡" }, { "4 photos NOT kept, photo space full", "未保留 4 張照片，對方照片空間已滿" },
                { "3 photos NOT kept, too little free space", "未保留 3 張照片，對方可用空間不足" }, { "4 photos NOT kept, no card there", "未保留 4 張照片，對方沒有傷患卡" },
                { "4 photos NOT kept, withdrawn", "未保留 4 張照片，已撤回" }, { "2 photos NOT kept, did not arrive", "未保留 2 張照片，檔案沒有送達" } };
        for (int i = 0; i < counts.length; i++) {
            int[] n = counts[i];
            MPSendListener l = Live.sending(Live.packedPhotos("s.zip"), PACKAGE, 4, "TEST-" + i, "TEST-X");
            l.mpAckReceived("TEST-X", null, 10);
            Live.receive(receipt("TEST-X", n[0], n[1], n[2], n[3], n[4], n[5]));
            Live.said(says[i]);
            if (n[0] > 0) Live.said(n[0] == 1 ? new String[] { "1 photo kept", "已保留 1 張照片" } : new String[] { "2 photos kept", "已保留 2 張照片" });
        }
    }

    @Test public void withoutAnAnswerItIsNotKnown() throws Exception {
        Live.sending(Live.packedPhotos("s.zip"), PACKAGE, 1, "TEST-QUIET", "TEST-X").mpAckReceived("TEST-X", null, 10);
        Thread.sleep(PhotoDelivery.ANSWER_MS - 5_000);
        assertFalse("an answer may still come", Live.hasSaid("TEST-QUIET"));
        Live.said(InAtak.texts(R.string.photo_no_answer, "TEST-QUIET", "TEST-X"));
        Live.receive(receipt("TEST-X", 1, 0, 0, 0, 0, 0));
        Live.said(InAtak.texts(R.string.photo_sent, "TEST-QUIET", "TEST-X"));
    }

    @Test public void onlyAReceiptForWhatWasSentCounts() throws Exception {
        Live.newCard(A, ROSTER, c -> { });
        String before = Live.card(A).canonical();
        Live.sending(Live.packedPhotos("s.zip"), PACKAGE, 1, "TEST-FORGED", "TEST-X").mpAckReceived("TEST-X", null, 10);
        Live.receive(receipt("TEST-STRANGER", 1, 0, 0, 0, 0, 0));
        Live.receive(receipt("TEST-X", 1, 0, 0, 0, 0, 0).replace(PACKAGE, OTHER));
        Live.receive(receipt("TEST-X", 2, 0, 0, 0, 0, 0));
        Live.receive(receipt("TEST-X", 1, 0, 0, 0, 0, 0).replace("v=\"1\"", "v=\"2\""));
        Thread.sleep(3000);
        assertFalse(Live.hasSaid("TEST-FORGED"));
        Live.receive(receipt("TEST-X", 0, 0, 1, 0, 0, 0));
        Live.said("1 photo NOT kept, photo space full", "未保留 1 張照片，對方照片空間已滿");
        Live.receive(receipt("TEST-X", 1, 0, 0, 0, 0, 0));
        Thread.sleep(3000);
        assertFalse("the first one stands", Live.hasSaid("TEST-FORGED"));
        assertEquals("no card changed", before, Live.card(A).canonical());
        assertEquals("nothing on the map", null, MapView.getMapView().getRootGroup().deepFindUID("CASKIT-PHOTOS-" + PACKAGE + "-TEST-X"));
    }

    @Test public void onlyPhotosOnTheCardAndHereAreOffered() throws Exception {
        Live.newCard(B, "TSTSN02", c -> { });
        Live.openCard(B, "TSTSN02");
        assertFalse("no photo", Live.canPress(R.string.photo_send));
        // Only now: opening B closed a form of A left by another test, and that lets go of A's photos.
        Photo here = Live.addPhoto(A, file("in.png", picture(0xff99aabb))), away = theirs(0xffaabbcc);
        received(with(here, away));
        assertEquals(2, Live.casualty(A).photos.size());
        Live.releasePhotos(A);
        assertTrue(Live.keepsPhoto(here.sha));
        Live.openCard(A, ROSTER);
        Live.tap(R.string.photo_send);
        Live.waitText(InAtak.texts(R.string.photo_send_title, Live.casualty(A).label()));
        String text = Live.message();
        assertTrue(text, text.contains("1"));
        String[] left = { "not on this device and is left out", "不在此裝置上，不會傳送" };
        assertTrue(text, text.contains(left[0]) || text.contains(left[1]));
        Live.tap(R.string.cancel);
    }

    @Test public void whenPhotosAreFullTheCardStillComes() throws Exception {
        Photo p = theirs(0xff13579b), early = theirs(0xff2468ac);
        Live.photosTake(PhotoLimit.bytes());
        received(with(p));
        assertEquals("the card has its photo record", p.sha, Live.casualty(A).photos.get(0).sha);
        gone(arrive(A, p));
        String[] full = { "casualty photo from MEDIC-B was not kept: the space for photos is full", "照片空間已滿" };
        Live.said(full);
        gone(arrive(B, early));
        Live.said(full);
        assertFalse(Live.hasPhoto(p.sha));
        assertEquals(Collections.emptyList(), Live.inPhotoFolder("incoming"));
        Live.photosTake(-1);
        gone(arrive(A, p));
        InAtak.waitFor("it is taken now", 10, () -> Live.hasPhoto(p.sha));
    }

    @Test public void onePhotoTooManyForTheMemoryDoesNotStopThePlugin() throws Exception {
        Photo p = theirs(0xff314159);
        received(with(p));
        File f = file("p.jpg", sender.read(p.sha));
        Object t = Live.takeIn(A, Live.noMemory(f, Live.photoFolder("tmp/" + p.sha + ".part")));
        assertEquals(1, Live.count(t, "dropped"));
        assertFalse(Live.hasPhoto(p.sha));
        assertEquals(Collections.emptyList(), Live.inPhotoFolder("tmp"));
        assertEquals("the same thread goes on", 1, Live.count(Live.takeIn(A, file("p.jpg", sender.read(p.sha))), "here"));
        assertTrue(Live.hasPhoto(p.sha));
        Live.sendPhotos(A, Live.noMemory(Collections.singletonList(p.sha), Live.photoFolder("outgoing")), "TEST-NOBODY");
        Live.said(InAtak.texts(R.string.photo_send_failed, "TEST"));
        assertEquals(Collections.emptyList(), Live.inPhotoFolder("outgoing"));
    }

    @Test public void whatWaitedTooLongGoesWhenMoreComes() throws Exception {
        Photo old = theirs(0xff271828), p = theirs(0xff161803);
        assertEquals(1, Live.count(Live.takeIn(B, file("old.jpg", sender.read(old.sha))), "waiting"));
        assertTrue(new File(Live.photoFolder("incoming"), old.sha + ".jpg").setLastModified(System.currentTimeMillis() - AttachmentStore.INCOMING_MS - 60_000));
        received(with(p));
        assertEquals(1, Live.count(Live.takeIn(A, file("p.jpg", sender.read(p.sha))), "here"));
        assertEquals("without a restart", Collections.emptyList(), Live.inPhotoFolder("incoming"));
    }

    @Test public void whatWaitsTooLongAndPackagesLeftBehindGoAtAStart() throws Exception {
        Photo p = theirs(0xffbbccdd), q = theirs(0xffccddee);
        AttachmentStore there = new AttachmentStore(new File(dir, "there"), () -> needed, () -> 800_000_000);
        assertFalse(there.takeIn(p.sha, sender.file(p.sha)));
        assertFalse(there.takeIn(q.sha, sender.file(q.sha)));
        File in = new File(dir, "there/incoming");
        long now = System.currentTimeMillis();
        assertTrue(new File(in, p.sha + ".jpg").setLastModified(now - AttachmentStore.INCOMING_MS - 60_000));
        File zip = sender.pack("left.zip", PhotoTransfer.manifest(PACKAGE, "n", A, "TEST-DEVICE-B", Collections.singletonList(p.sha)), Collections.singletonList(p.sha));
        there.tidy(now);
        sender.tidy(System.currentTimeMillis() + 5000);
        assertFalse(zip.exists());
        assertArrayEquals(new String[] { q.sha + ".jpg" }, in.list());
        needed.add(q.sha);
        assertEquals(1, there.adopt(null));
        assertTrue(there.has(q.sha));
        assertTrue("known to be wanted now", there.takeIn(q.sha, sender.file(q.sha)));
    }
}
