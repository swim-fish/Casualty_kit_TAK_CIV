package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.vipersq.casualtykit.atak.Dd1380Export.Format;
import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Dd1380;
import io.github.vipersq.casualtykit.core.Dd1380Sheet;
import io.github.vipersq.casualtykit.core.FullCard;

/** The DD1380 files as Android writes them, and the form images given back after use. */
@RunWith(InPlugin.class)
public class Dd1380ExportAndroidTest {
    private static Context plugin;
    private File dir;

    @BeforeClass public static void atak() throws Exception {
        InAtak.start();
        plugin = InAtak.pluginContext();
    }

    @Before public void folder() { dir = InAtak.emptyFolder("dd1380"); }

    @After public void clean() { InAtak.delete(dir); }

    @Test public void pdfInBothSizesAndLanguages() throws Exception {
        for (boolean a4 : new boolean[] { false, true })
            for (String lang : new String[] { "en", "zh-TW" })
                for (int pages = 2; pages <= 3; pages++) {
                    String what = (a4 ? "A4 " : "Letter ") + lang + " " + pages + " pages";
                    Casualty c = card(pages > 2);
                    List<File> files = Dd1380Export.write(plugin, c, form(c, lang), Format.PDF, a4, dir);
                    assertEquals(what, 1, files.size());
                    assertTrue(what, files.get(0).getName().endsWith(".pdf"));
                    try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(files.get(0), ParcelFileDescriptor.MODE_READ_ONLY);
                         PdfRenderer pdf = new PdfRenderer(fd)) {
                        if (pages == 2) assertEquals(what, 2, pdf.getPageCount());
                        else assertTrue(what + ": " + pdf.getPageCount(), pdf.getPageCount() > 2);
                        for (int i = 0; i < pdf.getPageCount(); i++)
                            try (PdfRenderer.Page p = pdf.openPage(i)) {
                                assertEquals(what, a4 ? 595 : 612, p.getWidth());
                                assertEquals(what, a4 ? 842 : 792, p.getHeight());
                                Bitmap b = Bitmap.createBitmap(p.getWidth(), p.getHeight(), Bitmap.Config.ARGB_8888);
                                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                                assertDrawn(what + " page " + (i + 1), b);
                            }
                    }
                }
        assertGivenBack(new ArrayList<Bitmap>());
        assertEquals("no part files are left", 8, dir.list().length);
    }

    @Test public void imagesInBothLanguages() throws Exception {
        float[] crop = Dd1380Sheet.CROP;
        int w = Math.round((crop[2] - crop[0]) * Dd1380Export.DPI / 72f), h = Math.round((crop[3] - crop[1]) * Dd1380Export.DPI / 72f);
        for (Format fmt : new Format[] { Format.PNG, Format.JPEG })
            for (String lang : new String[] { "en", "zh-TW" }) {
                Casualty c = card(false);
                List<File> files = Dd1380Export.write(plugin, c, form(c, lang), fmt, false, dir);
                assertEquals(2, files.size());
                for (int i = 0; i < 2; i++) {
                    String name = files.get(i).getName();
                    assertTrue(name, name.endsWith((i == 0 ? "-front." : "-back.") + fmt.ext));
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    Bitmap b = BitmapFactory.decodeFile(files.get(i).getPath(), o);
                    assertEquals(name, fmt.mime, o.outMimeType);
                    assertEquals(name, w, b.getWidth());
                    assertEquals(name, h, b.getHeight());
                    assertDrawn(name, b);
                }
            }
        assertGivenBack(new ArrayList<Bitmap>());
    }

    /** A card with every field: each value can be read in the PDF, and each tick, mark and value is on the page or image. */
    @Test public void everyFieldIsInEveryFile() throws Exception {
        Casualty c = FullCard.make("CASKIT-TEST-ANDROID-0002", 1797000000000L);
        for (String lang : new String[] { "en", "zh-TW" }) {
            Dd1380.Form f = form(c, lang);
            List<List<float[]>> marks = new ArrayList<>();
            List<List<String>> values = new ArrayList<>();
            for (int i = 0; i < 2; i++) { marks.add(new ArrayList<float[]>()); values.add(new ArrayList<String>()); record(f, i, marks.get(i), values.get(i)); }
            assertTrue("front: " + values.get(0).size(), values.get(0).size() > 40);
            assertTrue("back: " + values.get(1).size(), values.get(1).size() > 40);
            for (boolean a4 : new boolean[] { false, true }) {
                String what = (a4 ? "A4 " : "Letter ") + lang;
                File file = Dd1380Export.write(plugin, c, f, Format.PDF, a4, dir).get(0);
                try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY); PdfRenderer pdf = new PdfRenderer(fd)) {
                    assertEquals(what, 2, pdf.getPageCount());
                    for (int i = 0; i < 2; i++)
                        try (PdfRenderer.Page p = pdf.openPage(i)) {
                            Bitmap b = Bitmap.createBitmap(p.getWidth() * 3, p.getHeight() * 3, Bitmap.Config.ARGB_8888);
                            b.eraseColor(0xFFFFFFFF);
                            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                            assertMarks(what + " page " + i, b, marks.get(i), 3f, -Dd1380Sheet.offsetX(a4), 0f);
                            if (android.os.Build.VERSION.SDK_INT < 35) continue;
                            StringBuilder text = new StringBuilder();
                            for (android.graphics.pdf.content.PdfPageTextContent t : p.getTextContents()) text.append(t.getText());
                            String all = text.toString().replaceAll("\\s+", "");
                            for (String v : values.get(i)) assertTrue(what + " page " + i + ": " + v + " in " + all, all.contains(v.replaceAll("\\s+", "")));
                        }
                }
            }
            for (Format fmt : new Format[] { Format.PNG, Format.JPEG }) {
                List<File> files = Dd1380Export.write(plugin, c, f, fmt, false, dir);
                assertEquals(2, files.size());
                for (int i = 0; i < 2; i++)
                    assertMarks(files.get(i).getName(), BitmapFactory.decodeFile(files.get(i).getPath()), marks.get(i), Dd1380Export.DPI / 72f, Dd1380Sheet.CROP[0], Dd1380Sheet.CROP[1]);
            }
        }
    }

    /** What the sheet draws on a page: strokes and text by a place on them and their colour, and the values. */
    private static void record(Dd1380.Form f, int page, final List<float[]> marks, final List<String> values) {
        final Dd1380Export.AndroidPainter metrics = new Dd1380Export.AndroidPainter(plugin, null);
        Dd1380Export.sheet(plugin, f).draw(page, new Dd1380Sheet.Painter() {
            @Override public void background(String side, float x0, float y0, float x1, float y1) {}
            @Override public void line(float x0, float y0, float x1, float y1, float w, int argb) { marks.add(new float[] { x0, y0, x1, y1, argb == INK ? 1 : 0 }); }
            @Override public void outline(float[] xy, float w, int argb) {}
            @Override public void text(String s, float x, float y, float size, boolean bold, int argb) {
                if (argb != INK) return;
                values.add(s);
                marks.add(new float[] { x, y - size, x + textWidth(s, size, bold), y + 1, 2 });
            }
            @Override public float textWidth(String s, float size, boolean bold) { return metrics.textWidth(s, size, bold); }
        });
    }

    private static final int INK = 0xFF0D2A6B;

    /** Strokes have their colour all along; a text has ink in its rectangle. {@code (x0, y0)} is the corner of the image on the page. */
    private static void assertMarks(String what, Bitmap b, List<float[]> marks, float k, float x0, float y0) {
        for (float[] m : marks) {
            boolean ink = m[4] > 0;
            if (m[4] == 2) {
                boolean found = false;
                for (float y = m[1]; y <= m[3] && !found; y += 0.5f / k)
                    for (float x = m[0]; x <= m[2] && !found; x += 0.5f / k) found = coloured(b, (x - x0) * k, (y - y0) * k, true);
                assertTrue(what + ": text at " + m[0] + ", " + m[3], found);
            } else {
                for (float t = 0.2f; t < 0.9f; t += 0.3f)
                    assertTrue(what + ": stroke at " + m[0] + ", " + m[1], coloured(b, (m[0] + (m[2] - m[0]) * t - x0) * k, (m[1] + (m[3] - m[1]) * t - y0) * k, ink));
            }
        }
        b.recycle();
    }

    /** Blue as ink or red as the marks on the body, not the black and grey of the form. */
    private static boolean coloured(Bitmap b, float x, float y, boolean ink) {
        int px = Math.round(x - 0.5f), py = Math.round(y - 0.5f);
        if (px < 0 || py < 0 || px >= b.getWidth() || py >= b.getHeight()) return false;
        int p = b.getPixel(px, py), red = p >> 16 & 255, blue = p & 255;
        return ink ? blue - red > 40 : red - blue > 60;
    }

    @Test public void theFormImagesAreRecycledWithTheLastRelease() throws Exception {
        Casualty c = card(false);
        List<Bitmap> decoded;
        Dd1380Export.hold();
        try {
            for (String lang : new String[] { "en", "zh-TW" })
                Dd1380Export.bitmap(plugin, Dd1380Export.sheet(plugin, form(c, lang)), 0, 110f).recycle();
            decoded = new ArrayList<>(cache().values());
            assertEquals("one for each language", 2, decoded.size());

            // An export and the plugin stopping meanwhile leave them to the dialog.
            Dd1380Export.write(plugin, c, form(c, "en"), Format.JPEG, false, dir);
            Dd1380Export.clearCache();
            for (Bitmap b : decoded) assertFalse(b.isRecycled());
            decoded = new ArrayList<>(cache().values());
            assertTrue(decoded.size() > 2);
        } finally {
            Dd1380Export.release();
        }
        assertGivenBack(decoded);

        Dd1380Export.release(); // one too many must not count against the next user
        Dd1380Export.hold();
        Dd1380Export.bitmap(plugin, Dd1380Export.sheet(plugin, form(c, "en")), 0, 110f).recycle();
        decoded = new ArrayList<>(cache().values());
        assertFalse(decoded.get(0).isRecycled());
        Dd1380Export.release();
        assertGivenBack(decoded);
    }

    private static Casualty card(boolean longNotes) {
        Casualty c = new Casualty();
        c.uid = "CASKIT-TEST-ANDROID-0001";
        c.name = "TEST";
        StringBuilder notes = new StringBuilder("Alert. 已綁止血帶。");
        if (longNotes) for (int i = 0; i < 80; i++) notes.append("Reassessed, tourniquet tight. 再次評估，止血帶仍緊。");
        c.notes = notes.toString();
        return c;
    }

    private static Dd1380.Form form(Casualty c, String lang) { return Dd1380Export.form(c, "1234", false, lang); }

    @SuppressWarnings("unchecked")
    private static Map<String, Bitmap> cache() throws Exception {
        Field f = Dd1380Export.class.getDeclaredField("BACKGROUNDS");
        f.setAccessible(true);
        return (Map<String, Bitmap>) f.get(null);
    }

    private static void assertGivenBack(List<Bitmap> decoded) throws Exception {
        assertTrue(cache().isEmpty());
        for (Bitmap b : decoded) assertTrue(b.isRecycled());
    }

    /** Neither blank nor black: some of the page is dark and most of it is not. */
    static void assertDrawn(String what, Bitmap b) {
        int dark = 0, all = 0;
        for (int y = 0; y < b.getHeight(); y += 3)
            for (int x = 0; x < b.getWidth(); x += 3) {
                int p = b.getPixel(x, y);
                all++;
                if ((p >>> 24) > 127 && ((p >> 16 & 255) + (p >> 8 & 255) + (p & 255)) < 300) dark++;
            }
        b.recycle();
        assertTrue(what + ": dark " + dark + " of " + all, dark > all / 200 && dark < all / 2);
    }
}
