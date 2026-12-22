package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.widget.RadioButton;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import io.github.vipersq.casualtykit.atak.Dd1380Export.Format;
import io.github.vipersq.casualtykit.core.Casualty;

/** DD1380 files made with the export dialog of a card: PDF, PNG and JPEG, saved on the device and not shared. */
@RunWith(InPlugin.class)
public class Dd1380DialogTest {
    private static final String UID = Live.PREFIX + "DD1380-0001", ROSTER = "TSTF001";
    private final List<File> made = new ArrayList<>();
    private Casualty saved;
    private File expected;
    private int format, action;
    private boolean a4;
    private String lang;

    @Before public void card() throws Exception {
        Live.begin();
        format = Dd1380Export.lastFormat(); action = Dd1380Export.lastAction(); a4 = Dd1380Export.a4(); lang = Dd1380Export.lang();
        expected = InAtak.emptyFolder("dd1380-dialog");
        Live.newCard(UID, ROSTER, null);
        saved = Live.casualty(UID);
        Live.openCard(UID, ROSTER);
        // Not saved: the form is of what the screen shows.
        Live.type(R.string.hint_unit, "EDITED-UNIT");
        InAtak.waitFor("the edit", 10, () -> Live.draft(UID) != null);
    }

    @After public void clean() throws Exception {
        for (File f : made) f.delete();
        Dd1380Export.setLast(format, action);
        Dd1380Export.setA4(a4);
        Dd1380Export.setLang(lang);
        InAtak.delete(expected);
        Live.end();
    }

    @Test public void pdfLetterEnglish() throws Exception { export(Format.PDF, false, "en"); }
    @Test public void pdfA4Chinese() throws Exception { export(Format.PDF, true, "zh-TW"); }
    @Test public void pdfA4English() throws Exception { export(Format.PDF, true, "en"); }
    @Test public void pdfLetterChinese() throws Exception { export(Format.PDF, false, "zh-TW"); }
    @Test public void png() throws Exception { export(Format.PNG, false, "zh-TW"); }
    @Test public void jpeg() throws Exception { export(Format.JPEG, false, "en"); }

    private void export(Format fmt, boolean onA4, String language) throws Exception {
        fill(fmt, onA4, language, R.string.dd1380_save);
        // The form gives the minute it was made, and the files are compared with ones made right after.
        long intoMinute = System.currentTimeMillis() % 60000;
        if (intoMinute > 35000) Thread.sleep(60000 - intoMinute);
        Live.tap(R.string.dd1380_do);
        Live.waitText(InAtak.texts(R.string.dd1380_saved));
        String[] lines = Live.message().split("\n");
        for (int i = 1; i < lines.length; i++) made.add(new File(Dd1380Export.folder(), lines[i]));
        assertTrue(lines[0], lines[0].contains(Dd1380Export.folder().getPath()));
        assertEquals("one PDF, or an image of each side", fmt == Format.PDF ? 1 : 2, made.size());

        Context plugin = InAtak.pluginContext();
        Casualty edited = Live.draft(UID).casualty();
        assertEquals("EDITED-UNIT", edited.unit);
        List<Bitmap> got = pages(made, fmt, onA4),
                want = pages(Dd1380Export.write(plugin, edited, Dd1380Export.form(edited, "1234", false, language), fmt, onA4, expected), fmt, onA4),
                before = pages(Dd1380Export.write(plugin, saved, Dd1380Export.form(saved, "1234", false, language), fmt, onA4, expected), fmt, onA4);
        assertEquals(2, got.size());
        for (int i = 0; i < 2; i++) assertTrue("page " + (i + 1) + " is of the card on screen", got.get(i).sameAs(want.get(i)));
        assertFalse("the edit is on the front", got.get(0).sameAs(before.get(0)));
        for (Bitmap b : got) Dd1380ExportAndroidTest.assertDrawn(fmt.name(), b);
        assertEquals("the card is not changed", "OLD-UNIT", Live.casualty(UID).unit);
    }

    /** Opens the export dialog of the card on screen and makes these choices in it. */
    static void fill(Format fmt, boolean onA4, String language, int action) throws Exception {
        open();
        radio(fmt == Format.PDF ? "PDF" : fmt == Format.PNG ? "PNG" : "JPEG");
        radio(onA4 ? "A4" : "Letter");
        radio(InAtak.texts(language.equals("en") ? R.string.dd1380_lang_en : R.string.dd1380_lang_zh));
        radio(InAtak.texts(action));
        Live.type(R.string.dd1380_last4_hint, "1234");
    }

    static void open() throws Exception {
        Live.tap(R.string.dd1380_export);
        InAtak.waitFor("the export dialog", 10, () -> {
            if (Live.shows(Live.is(InAtak.texts(R.string.dd1380_notice)))) Live.tap(R.string.ok);
            return Live.shows(Live.is(InAtak.texts(R.string.dd1380_do)));
        });
    }

    private static void radio(String... label) throws Exception { Live.tap(RadioButton.class, Live.is(label), label[0]); }

    static List<Bitmap> pages(List<File> files, Format fmt, boolean onA4) throws Exception {
        List<Bitmap> out = new ArrayList<>();
        if (fmt != Format.PDF) {
            for (File f : files) {
                assertTrue(f.getName(), f.getName().endsWith((out.isEmpty() ? "-front." : "-back.") + fmt.ext));
                BitmapFactory.Options o = new BitmapFactory.Options();
                Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
                assertEquals(f.getName(), fmt.mime, o.outMimeType);
                out.add(b);
            }
            return out;
        }
        assertTrue(files.get(0).getName().endsWith(".pdf"));
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(files.get(0), ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer pdf = new PdfRenderer(fd)) {
            for (int i = 0; i < pdf.getPageCount(); i++)
                try (PdfRenderer.Page p = pdf.openPage(i)) {
                    assertEquals(onA4 ? 595 : 612, p.getWidth());
                    assertEquals(onA4 ? 842 : 792, p.getHeight());
                    Bitmap b = Bitmap.createBitmap(p.getWidth() * 2, p.getHeight() * 2, Bitmap.Config.ARGB_8888);
                    p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    out.add(b);
                }
        }
        return out;
    }
}
