package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.EditText;
import android.widget.RadioButton;

import com.atakmap.android.contact.ContactPresenceDropdown;
import com.atakmap.android.ipc.AtakBroadcast;
import com.atakmap.android.missionpackage.api.MissionPackageApi;
import com.atakmap.android.missionpackage.file.MissionPackageContent;
import com.atakmap.android.missionpackage.file.MissionPackageManifest;
import com.atakmap.coremap.filesystem.FileSystemUtils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

import io.github.vipersq.casualtykit.atak.Dd1380Export.Format;

/**
 * What happens to a DD1380 file after it is made: shared, sent and opened. Android and ATAK are
 * asked for real, but the other app is never started and nobody is chosen, so nothing leaves the device.
 */
@RunWith(InPlugin.class)
public class Dd1380ShareTest {
    private static final String UID = Live.PREFIX + "SHARE-0001", ROSTER = "TSTS001", NAME = "TESTNAME";
    private final List<Intent> started = Collections.synchronizedList(new ArrayList<Intent>()), sent = Collections.synchronizedList(new ArrayList<Intent>());
    private boolean noApp;
    private int format, action;
    private boolean a4;
    private String lang, last4;
    private TreeSet<String> before;

    /** Takes every activity ATAK would start, and starts none. */
    private final Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor() {
        @Override public Instrumentation.ActivityResult onStartActivity(Intent i) {
            started.add(i);
            if (noApp) throw new ActivityNotFoundException("no app in this test");
            return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null);
        }
    };

    private final BroadcastReceiver contacts = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { sent.add(i); }
    };

    @Before public void card() throws Exception {
        Live.begin();
        format = Dd1380Export.lastFormat(); action = Dd1380Export.lastAction(); a4 = Dd1380Export.a4(); lang = Dd1380Export.lang(); last4 = Dd1380Export.myLast4();
        before = files();
        Live.newCard(UID, ROSTER, null);
        Live.openCard(UID, ROSTER);
        InAtak.instrumentation().addMonitor(monitor);
        InAtak.onUi(() -> { AtakBroadcast.getInstance().registerReceiver(contacts, new AtakBroadcast.DocumentedIntentFilter(ContactPresenceDropdown.SEND_LIST)); return null; });
    }

    @After public void clean() throws Exception {
        InAtak.instrumentation().removeMonitor(monitor);
        InAtak.onUi(() -> { AtakBroadcast.getInstance().unregisterReceiver(contacts); return null; });
        for (File f : made()) f.delete();
        Dd1380Export.setLast(format, action);
        Dd1380Export.setA4(a4);
        Dd1380Export.setLang(lang);
        Dd1380Export.setMyLast4(last4);
        Live.end();
    }

    private static TreeSet<String> files() {
        TreeSet<String> out = new TreeSet<>();
        String[] all = Dd1380Export.folder().list();
        if (all != null) Collections.addAll(out, all);
        return out;
    }

    private List<File> made() {
        List<File> out = new ArrayList<>();
        for (String n : files()) if (!before.contains(n)) out.add(new File(Dd1380Export.folder(), n));
        return out;
    }

    private static byte[] bytes(InputStream from) throws Exception {
        try (InputStream in = from) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    /** The app chosen can read the very file, through a content address. */
    private static void assertGives(Uri uri, File file) throws Exception {
        assertEquals("content", uri.getScheme());
        Context atak = InAtak.instrumentation().getTargetContext();
        assertArrayEquals(file.getName(), bytes(new FileInputStream(file)), bytes(atak.getContentResolver().openInputStream(uri)));
        assertTrue(uri.toString(), uri.getLastPathSegment().endsWith(file.getName()));
    }

    private Intent shared(Format fmt) throws Exception {
        Dd1380DialogTest.fill(fmt, fmt == Format.PDF, "en", R.string.dd1380_share);
        Live.tap(R.string.dd1380_do);
        InAtak.waitFor("the share sheet", 20, () -> !started.isEmpty());
        assertEquals(1, started.size());
        Intent chooser = started.get(0);
        assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
        assertTrue((chooser.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        Intent i = chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertEquals(fmt.mime, i.getType());
        assertTrue((i.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        assertEquals("DD1380 " + ROSTER, i.getStringExtra(Intent.EXTRA_SUBJECT));
        for (File f : made()) assertFalse("no name in a file name", f.getName().contains(NAME) || f.getName().contains(ROSTER));
        return i;
    }

    @Test public void aPdfIsSharedAsOneFile() throws Exception {
        Intent i = shared(Format.PDF);
        assertEquals(Intent.ACTION_SEND, i.getAction());
        assertEquals(1, made().size());
        assertGives(i.getParcelableExtra(Intent.EXTRA_STREAM), made().get(0));
    }

    @Test public void imagesAreSharedWithBothSides() throws Exception {
        for (Format fmt : new Format[] { Format.PNG, Format.JPEG }) {
            Intent i = shared(fmt);
            assertEquals(Intent.ACTION_SEND_MULTIPLE, i.getAction());
            List<Uri> uris = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            assertEquals(2, uris.size());
            List<File> files = made(); // "-back" sorts before "-front"
            assertEquals(2, files.size());
            assertGives(uris.get(0), files.get(1));
            assertGives(uris.get(1), files.get(0));
            for (File f : files) assertTrue(f.delete());
            started.clear();
            Live.openCard(UID, ROSTER);
        }
    }

    private static List<String> packages() {
        List<String> out = new ArrayList<>();
        for (String d : new String[] { "tools/datapackage", "tools/datapackage/transfer", "tools/datapackage/incoming" }) {
            String[] n = FileSystemUtils.getItem(d).list();
            if (n != null) for (String x : n) if (x.contains("DD1380")) out.add(d + "/" + x);
        }
        return out;
    }

    @Test public void sendingAsksForContactsWithThePackageAndCancellingLeavesNone() throws Exception {
        List<String> were = packages();
        for (Format fmt : new Format[] { Format.PDF, Format.PNG }) {
            for (File f : made()) assertTrue(f.delete());
            sent.clear();
            Live.openCard(UID, ROSTER);
            Dd1380DialogTest.fill(fmt, false, "zh-TW", R.string.dd1380_send);
            Live.tap(R.string.dd1380_do);
            InAtak.waitFor("ATAK's contact list", 20, () -> !sent.isEmpty());
            Intent i = sent.get(0);
            MissionPackageManifest m = i.getParcelableExtra(MissionPackageApi.INTENT_EXTRA_MISSIONPACKAGEMANIFEST);
            List<File> files = made();
            assertEquals(fmt == Format.PDF ? 1 : 2, files.size());
            TreeSet<String> want = new TreeSet<>(), got = new TreeSet<>();
            for (File f : files) want.add(f.getName());
            for (MissionPackageContent c : m.getFiles()) got.add(new File((String) c.getParameterValue(MissionPackageContent.PARAMETER_LOCALPATH)).getName());
            assertEquals(want, got);
            assertTrue("no map item goes with it", m.getMapItems().isEmpty());
            assertTrue(m.getName(), m.getName().startsWith("DD1380-CAS-"));
            assertFalse(m.getName(), m.getName().contains(ROSTER) || m.getName().contains(NAME));
            assertTrue("a broadcast to everyone is not offered", i.getBooleanExtra("disableBroadcast", false));
            assertTrue("no activity of another app", started.isEmpty());
        }
        Live.closePane();
        Thread.sleep(1500);
        assertEquals(were, packages());
    }

    private void save() throws Exception {
        Dd1380DialogTest.fill(Format.PDF, true, "en", R.string.dd1380_save);
        Live.tap(R.string.dd1380_do);
        Live.waitText(InAtak.texts(R.string.dd1380_saved));
        assertTrue("saving alone starts nothing", started.isEmpty());
    }

    @Test public void aSavedFileIsOpenedInAViewer() throws Exception {
        save();
        Live.tap(R.string.dd1380_open);
        InAtak.waitFor("the viewer", 10, () -> !started.isEmpty());
        Intent i = started.get(0);
        assertEquals(Intent.ACTION_VIEW, i.getAction());
        assertEquals("application/pdf", i.getType());
        assertTrue((i.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        assertGives(i.getData(), made().get(0));
    }

    @Test public void withoutAnAppForItTheFileStaysAndAMessageSaysSo() throws Exception {
        save();
        noApp = true;
        Live.tap(R.string.dd1380_open);
        Live.said(InAtak.texts(R.string.dd1380_failed, "no app in this test"));
        assertEquals(1, made().size());
    }

    /** Page size, language and the first responder's last four, set under SETTINGS, are those of the next export. */
    @Test public void theSettingsAreUsedForTheNextExport() throws Exception {
        MessagesTest.settings();
        choose(R.string.dd1380_page, "A4");
        choose(R.string.dd1380_lang, InAtak.texts(R.string.dd1380_lang_zh));
        for (String four : new String[] { "98", "9876" }) {
            Live.tap(R.string.dd1380_my_last4_edit);
            InAtak.onUi(() -> { Live.find(EditText.class, v -> true).setText(four); return null; });
            Live.tap(R.string.ok);
            if (four.length() < 4) { Live.said(R.string.dd1380_last4_invalid); assertEquals(last4, Dd1380Export.myLast4()); }
        }
        Live.waitText(InAtak.texts(R.string.dd1380_my_last4_value, "9876"));
        assertTrue(Dd1380Export.a4());
        assertEquals("zh-TW", Dd1380Export.lang());

        Live.openCard(UID, ROSTER);
        Dd1380DialogTest.open();
        String[] zh = InAtak.texts(R.string.dd1380_lang_zh);
        for (String[] on : new String[][] { { "A4" }, zh })
            assertTrue(on[0], InAtak.onUi(() -> ((RadioButton) Live.find(RadioButton.class, Live.is(on))).isChecked()));
        Live.tap(RadioButton.class, Live.is("PDF"), "PDF");
        Live.tap(RadioButton.class, Live.is(InAtak.texts(R.string.dd1380_save)), "Save");
        Live.tap(R.string.dd1380_do);
        Live.waitText(InAtak.texts(R.string.dd1380_saved));
        assertEquals(2, Dd1380DialogTest.pages(made(), Format.PDF, true).size()); // each page is checked to be A4
        assertEquals("9876", Dd1380Export.form(Live.casualty(UID), "", false, "zh-TW").responderLast4);
    }

    private static void choose(int label, String... item) throws Exception {
        Live.tap(android.widget.Button.class, Live.has(InAtak.texts(label)), InAtak.texts(label)[0]);
        Live.pick(item);
    }
}
