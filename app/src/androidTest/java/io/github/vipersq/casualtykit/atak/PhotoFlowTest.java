package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.List;

import io.github.vipersq.casualtykit.core.Photo;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.store.Draft;

/**
 * Photos on the card screen (AT18): taken and picked, on a new and a saved card, with the card
 * changed, withdrawn or left meanwhile. The camera is not opened; the test answers for it.
 */
@RunWith(InPlugin.class)
public class PhotoFlowTest {
    private static final String A = Live.PREFIX + "PIC-A", B = Live.PREFIX + "PIC-B", ROSTER_A = "TSTPIC1", ROSTER_B = "TSTPIC2";
    private List<Instrumentation.ActivityMonitor> noCamera;
    private File dir;
    /** A card made on the form of a new casualty, to be removed. */
    private String made;

    @Before public void cards() throws Exception {
        Live.begin();
        noCamera = Live.noCamera();
        Live.reminder(true, true);
        dir = InAtak.emptyFolder("pic-flow");
        Live.newCard(A, ROSTER_A, null);
        Live.newCard(B, ROSTER_B, null);
    }

    @After public void clean() throws Exception {
        for (Instrumentation.ActivityMonitor m : noCamera) InAtak.instrumentation().removeMonitor(m);
        try {
            // An answer nothing waits for any more.
            if (Live.asked()) Live.finished(Live.askedCode(), false, null);
            if (made != null) { Live.closePane(); Live.forget(made); }
            Live.reminder(true, false);
            Live.end();
        } finally { InAtak.delete(dir); }
    }

    private static byte[] picture(int colour) {
        Bitmap b = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888);
        b.eraseColor(colour);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
        return out.toByteArray();
    }

    private static Photo inDraft(final String uid) throws Exception {
        InAtak.waitFor("a photo in the draft of " + uid, 15, () -> { Draft d = Live.draft(uid); return d != null && d.casualty().photos.size() == 1; });
        Photo p = Live.draft(uid).casualty().photos.get(0);
        assertTrue("its file", Live.keepsPhoto(p.sha));
        return p;
    }

    private static void received(String uid, Live.Change change) throws Exception { Live.receive(Live.edited(Live.card(uid), "TEST-DEVICE-B", "MEDIC-B", change)); }

    private static void withdrawn(String uid) throws Exception {
        Card gone = Live.card(uid);
        gone.voidCard("TEST-DEVICE-B", System.currentTimeMillis(), "withdrawn");
        gone.callsign("TEST-DEVICE-B", "MEDIC-B");
        Live.receive(gone);
    }

    /** Presses the tile of the only photo that is not saved. */
    private static void openUnsaved() throws Exception { Live.tap(R.string.photo_unsaved); Live.waitText(InAtak.texts(R.string.photo_close)); }

    @Test public void aPhotoOnANewCardWaitsForItsFirstSave() throws Exception {
        Live.reminder(true, false);
        made = Live.newForm();
        Live.tap(R.string.photo_take);
        Live.waitText(InAtak.texts(R.string.photo_reminder));
        assertFalse("only after the reminder", Live.asked());
        Live.tap(R.string.ok);
        InAtak.waitFor("the camera was asked for", 10, Live::asked);
        assertNull("nothing on the form yet", Live.draft(made));
        Live.cameraGives(picture(0xff102030));
        Photo p = inDraft(made);
        assertNull("no card before Save", Live.card(made));
        assertTrue(Live.shows(Live.is(InAtak.texts(R.string.photo_unsaved))));
        // The reminder comes once.
        Live.tap(R.string.photo_pick);
        InAtak.waitFor("the picker, without a reminder", 10, Live::asked);
        Live.finished(Live.askedCode(), false, null);
        Live.said(R.string.photo_cancelled);

        Live.tap(R.string.save_only);
        InAtak.waitFor("saved", 10, () -> Live.card(made) != null);
        assertEquals(p.sha, Live.casualty(made).photos.get(0).sha);
        assertNull(Live.draft(made));
        assertTrue(Live.keepsPhoto(p.sha));
    }

    @Test public void aNewCardLeftForTheListKeepsThePhoto() throws Exception {
        made = Live.newForm();
        Live.tap(R.string.photo_take);
        InAtak.waitFor("the camera was asked for", 10, Live::asked);
        Live.closePane();
        assertNull("nothing was entered", Live.draft(made));
        Live.cameraGives(picture(0xff203040));
        inDraft(made);
        assertTrue(Live.draft(made).isNew);
        assertNull(Live.card(made));
    }

    @Test public void aPhotoGoesToTheCardItWasTakenFor() throws Exception {
        String before = Live.card(A).canonical();
        Live.openCard(A, ROSTER_A);
        Live.tap(R.string.photo_take);
        InAtak.waitFor("the camera was asked for", 10, Live::asked);
        Live.openCard(B, ROSTER_B);
        Live.cameraGives(picture(0xff304050));
        Photo p = inDraft(A);
        assertFalse(Live.draft(A).isNew);
        assertNull("not the card that is open", Live.draft(B));
        assertFalse(Live.shows(Live.is(InAtak.texts(R.string.photo_unsaved))));
        assertEquals("nothing on the card before Save", before, Live.card(A).canonical());

        Live.openCard(A, ROSTER_A);
        Live.waitPart(R.string.draft_from);
        Live.tap(R.string.discard_edits);
        assertTrue(Live.message(), Live.message().contains(q(1)[0]) || Live.message().contains(q(1)[1]));
        Live.tap(R.string.discard);
        InAtak.waitFor("the draft gone", 10, () -> Live.draft(A) == null);
        assertFalse(Live.keepsPhoto(p.sha));
        assertEquals(before, Live.card(A).canonical());
    }

    private static String[] q(int n) throws Exception {
        // The text around the number, in both languages.
        return new String[] { n + " photo that is not saved", "\u5c1a\u672a\u5132\u5b58\u7684 " + n + " \u5f35\u7167\u7247" };
    }

    @Test public void theCardChangesWhileTheCameraIsOpen() throws Exception {
        Live.openCard(A, ROSTER_A);
        Live.tap(R.string.photo_pick);
        InAtak.waitFor("the picker was asked for", 10, Live::asked);
        received(A, c -> c.unit = "NEW-UNIT");
        File f = new File(dir, "in.png");
        try (OutputStream os = new FileOutputStream(f)) { os.write(picture(0xff405060)); }
        Live.pickerGives(f);
        Photo p = inDraft(A);
        assertTrue("what was picked is not touched", f.exists());
        Live.tap(R.string.card_reload);
        InAtak.waitFor("the change", 10, () -> Live.typed(R.string.hint_unit).equals("NEW-UNIT"));
        assertTrue("still on the form", Live.shows(Live.is(InAtak.texts(R.string.photo_unsaved))));
        Live.tap(R.string.save_only);
        InAtak.waitFor("saved", 10, () -> Live.casualty(A).photos.size() == 1);
        assertEquals("NEW-UNIT", Live.casualty(A).unit);
        assertTrue(Live.keepsPhoto(p.sha));
    }

    @Test public void theCardIsWithdrawnWhileTheCameraIsOpen() throws Exception {
        Live.openCard(A, ROSTER_A);
        Live.tap(R.string.photo_take);
        InAtak.waitFor("the camera was asked for", 10, Live::asked);
        withdrawn(A);
        Live.cameraGives(picture(0xff506070));
        Photo p = inDraft(A);
        Live.closePane();
        assertTrue("kept with the draft", Live.keepsPhoto(p.sha));
        // Shown from its draft, to look at only.
        Live.open("");
        Live.tap(TextView.class, Live.has(InAtak.texts(R.string.drafts_show_only)), "only the drafts");
        Live.tapRow(ROSTER_A);
        Live.waitPart(R.string.draft_withdrawn_note);
        assertFalse(Live.shows(Live.is(InAtak.texts(R.string.photo_take))));
        Live.tap(TextView.class, v -> v.getText().toString().startsWith(String.valueOf(shown(p))), "the photo");
        Live.waitText(InAtak.texts(R.string.photo_close));
        assertFalse(Live.shows(Live.is(InAtak.texts(R.string.photo_remove))));
        Live.tap(R.string.photo_close);
        Live.tap(R.string.discard_edits);
        Live.tap(R.string.discard);
        InAtak.waitFor("the draft gone", 10, () -> Live.draft(A) == null);
        assertFalse(Live.keepsPhoto(p.sha));
    }

    /** What is under a tile without a caption: its time, as the screens show it. */
    private static String shown(Photo p) {
        try { return Live.shownTime(p.time); } catch (Exception e) { throw new AssertionError(e); }
    }

    @Test public void aWithdrawnCardThatIsClosedGetsNoPhoto() throws Exception {
        Live.openCard(A, ROSTER_A);
        Live.tap(R.string.photo_take);
        InAtak.waitFor("the camera was asked for", 10, Live::asked);
        Live.closePane();
        withdrawn(A);
        Live.cameraGives(picture(0xff607080));
        Live.said(R.string.photo_no_card);
        assertNull(Live.draft(A));
    }

    @Test public void whatIsNoPictureAndLateAnswersAddNothing() throws Exception {
        Live.openCard(A, ROSTER_A);
        Live.tap(R.string.photo_take);
        InAtak.waitFor("the camera was asked for", 10, Live::asked);
        int first = Live.askedCode();
        Live.cameraGives(new byte[] { 1, 2, 3 });
        Live.said(R.string.photo_unreadable);
        Live.tap(R.string.photo_take);
        InAtak.waitFor("the camera was asked for", 10, Live::asked);
        Live.finished(first, true, null);
        assertTrue("still waiting for its own answer", Live.asked());
        Live.cameraGives(null);
        Live.said(R.string.photo_cancelled);
        assertNull(Live.draft(A));
        assertTrue(Live.canPress(R.string.save_only));
    }

    @Test public void whenPhotosAreFullTheCameraDoesNotOpen() throws Exception {
        assertFalse("a limit of this device is not shared", io.github.vipersq.casualtykit.core.SettingsFile.KEYS.contains(PhotoLimit.KEY));
        assertEquals("999 MB, 1.0 GB, 1.6 GB, 1.7 GB, 0 MB, 1 MB", PhotoLimit.text(999_000_000) + ", " + PhotoLimit.text(999_000_001) + ", " + PhotoLimit.text(1_600_000_000)
                + ", " + PhotoLimit.text(1_600_000_001) + ", " + PhotoLimit.text(0) + ", " + PhotoLimit.text(1));
        int was = PhotoLimit.index();
        try {
            PhotoLimit.set(0);
            Live.photosTake(400_000_000);
            Live.openCard(A, ROSTER_A);
            for (int id : new int[] { R.string.photo_take, R.string.photo_pick }) {
                Live.tap(id);
                Live.said(InAtak.texts(R.string.photo_limit_full, "400 MB"));
                assertFalse(Live.asked());
            }
            // More room, without a restart.
            PhotoLimit.set(1);
            Live.tap(R.string.photo_take);
            InAtak.waitFor("the camera was asked for", 10, Live::asked);
            // Full before the photo is there: refused all the same.
            Live.photosTake(800_000_000);
            Live.cameraGives(picture(0xff708090));
            Live.said(InAtak.texts(R.string.photo_limit_full, "800 MB"));
            assertNull(Live.draft(A));
        } finally {
            PhotoLimit.set(was);
            Live.photosTake(-1);
        }
    }

    /** Every start of another app fails with this. */
    private static final class Refusing extends Instrumentation.ActivityMonitor {
        final RuntimeException with;
        Refusing(RuntimeException with) { this.with = with; }
        @Override public Instrumentation.ActivityResult onStartActivity(android.content.Intent i) { throw with; }
    }

    @Test public void aCameraOrPickerThatDoesNotOpenIsSaid() throws Exception {
        Live.openCard(A, ROSTER_A);
        for (Instrumentation.ActivityMonitor m : noCamera) InAtak.instrumentation().removeMonitor(m);
        RuntimeException none = new android.content.ActivityNotFoundException("test"), denied = new SecurityException("test");
        int[][] tries = { { R.string.photo_take, R.string.photo_no_permission }, { R.string.photo_take, R.string.photo_no_camera }, { R.string.photo_pick, R.string.photo_no_picker } };
        for (int i = 0; i < tries.length; i++) {
            Refusing r = new Refusing(i == 0 ? denied : none);
            InAtak.instrumentation().addMonitor(r);
            try {
                Live.tap(tries[i][0]);
                Live.said(tries[i][1]);
                assertFalse(Live.asked());
            } finally { InAtak.instrumentation().removeMonitor(r); }
        }
        assertNull(Live.draft(A));
    }

    @Test public void aCaptionAndARemovalAreEditsToo() throws Exception {
        Live.openCard(A, ROSTER_A);
        Live.tap(R.string.photo_take);
        Live.cameraGives(picture(0xff708090));
        Photo p = inDraft(A);
        openUnsaved();
        Live.tap(R.string.photo_caption_edit);
        Live.type(R.string.photo_caption_hint, "Left thigh");
        Live.tap(R.string.ok);
        InAtak.waitFor("the caption in the draft", 10, () -> Live.draft(A).casualty().photos.get(0).caption.equals("Left thigh"));
        Live.tap(R.string.photo_close);
        Live.tap(R.string.save_only);
        InAtak.waitFor("saved", 10, () -> Live.casualty(A).photos.size() == 1);
        assertEquals("Left thigh", Live.casualty(A).photos.get(0).caption);
        String saved = Live.card(A).canonical();

        Live.openCard(A, ROSTER_A);
        assertNull(Live.draft(A));
        InAtak.waitFor("the image", 10, () -> InAtak.onUi(Live::photoImages) == 1);
        Live.tap(TextView.class, Live.is("Left thigh"), "the photo");
        InAtak.waitFor("the large image", 10, () -> InAtak.onUi(Live::photoImages) == 2);
        Live.tap(R.string.photo_remove);
        Live.tap(R.string.remove);
        InAtak.waitFor("the removal in the draft", 10, () -> { Draft d = Live.draft(A); return d != null && d.casualty().photos.isEmpty(); });
        assertEquals("not on the card before Save", saved, Live.card(A).canonical());
        assertTrue(Live.keepsPhoto(p.sha));
        Live.tap(R.string.discard_edits);
        Live.tap(R.string.discard);
        InAtak.waitFor("the draft gone", 10, () -> Live.draft(A) == null);
        assertTrue("back on the card", Live.keepsPhoto(p.sha));
        assertEquals(0, (int) InAtak.onUi(Live::photoImages));

        Live.openCard(A, ROSTER_A);
        InAtak.waitFor("the image", 10, () -> InAtak.onUi(Live::photoImages) == 1);
        Live.closePane();
        InAtak.waitFor("the images are given back with the pane", 10, () -> InAtak.onUi(Live::photoImages) == 0);
    }

    @Test public void aFullCardTakesNoMoreAndSaysWhosePhotosAreMissing() throws Exception {
        received(A, c -> {
            for (int i = 0; i < Photo.MAX_PER_CARD; i++) c.photos.add(new Photo(1000 + i, String.format(java.util.Locale.US, "%064x", i + 1), 9, 4, 3, "far " + i));
        });
        Live.openCard(A, ROSTER_A);
        Live.waitPart(R.string.photo_not_here);
        assertTrue(Live.shows(Live.has("MEDIC-B")));
        assertTrue(Live.shows(Live.has(InAtak.texts(R.string.photo_full))));
        assertFalse(Live.canPress(R.string.photo_take));
        assertFalse(Live.canPress(R.string.photo_pick));
        assertNull("opening it is no edit", Live.draft(A));
    }
}
