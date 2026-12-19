package io.github.vipersq.casualtykit.atak;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.pdf.PdfDocument;
import android.os.Debug;
import android.os.SystemClock;
import android.util.Log;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Dd1380Sheet;
import io.github.vipersq.casualtykit.core.PdfText;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Measurements for step B0 of the DD1380 batch plan (debug only): how time, Java heap and native
 * memory grow when many cards go into one PdfDocument or one ZIP of images. Writes
 * DD1380-B0-&lt;n&gt;.pdf or .zip into atak/export/dd1380/ and logs under CasualtyKit.
 */
final class Dd1380Measure {
    private static final String TAG = "CasualtyKit";

    private Dd1380Measure() {}

    private static String mem() {
        Runtime r = Runtime.getRuntime();
        long heap = (r.totalMemory() - r.freeMemory()) >> 20;
        return "heap " + heap + "/" + (r.maxMemory() >> 20) + " MB, native " + (Debug.getNativeHeapAllocatedSize() >> 20)
                + " MB, pss " + (Debug.getPss() >> 10) + " MB";
    }

    /** Peaks over a whole run, in MB. */
    private static long peakHeap, peakNative;

    private static void peak() {
        Runtime r = Runtime.getRuntime();
        peakHeap = Math.max(peakHeap, (r.totalMemory() - r.freeMemory()) >> 20);
        peakNative = Math.max(peakNative, Debug.getNativeHeapAllocatedSize() >> 20);
    }

    /**
     * Splits {@code cards} into parts of equal size of at most {@code part} cards (all in one file
     * when {@code part} is 0), as the batch export will; {@code keep} false deletes each file once
     * measured, so large runs do not fill the phone.
     */
    static void run(List<Casualty> cards, String fmt, boolean a4, String lang, boolean plain, int part, boolean keep) throws Exception {
        int parts = part <= 0 ? 1 : (cards.size() + part - 1) / part;
        int size = (cards.size() + parts - 1) / parts;
        peakHeap = 0; peakNative = 0;
        long t0 = SystemClock.uptimeMillis(), bytes = 0;
        Log.i(TAG, "b0 batch " + cards.size() + " cards in " + parts + " part(s) of up to " + size);
        for (int i = 0; i < parts; i++) {
            List<Casualty> sub = cards.subList(i * size, Math.min(cards.size(), (i + 1) * size));
            File f = run(sub, fmt, a4, lang, plain, parts == 1 ? "" : "-p" + (i + 1));
            bytes += f.length();
            if (!keep && !f.delete()) Log.w(TAG, "b0 could not delete " + f);
        }
        Log.i(TAG, "b0 batch done " + cards.size() + " cards, " + parts + " part(s), " + bytes + " bytes in "
                + (SystemClock.uptimeMillis() - t0) + " ms; peak heap " + peakHeap + " MB, peak native " + peakNative + " MB");
    }

    private static File run(List<Casualty> cards, String fmt, boolean a4, String lang, boolean plain, String suffix) throws Exception {
        File dir = Dd1380Export.folder();
        Runtime.getRuntime().gc();
        Log.i(TAG, "b0 start " + cards.size() + " cards " + fmt + (a4 ? " A4 " : " Letter ") + lang + "; " + mem());
        long t0 = SystemClock.uptimeMillis();
        File result;
        int pages = 0;
        if (fmt == null || "pdf".equals(fmt)) {
            float w = a4 ? Dd1380Sheet.A4_W : Dd1380Sheet.LETTER_W, h = a4 ? Dd1380Sheet.A4_H : Dd1380Sheet.LETTER_H;
            File file = new File(dir, "DD1380-B0-" + cards.size() + suffix + ".pdf");
            result = file;
            PdfDocument doc = new PdfDocument();
            try {
                for (int k = 0; k < cards.size(); k++) {
                    Casualty c = cards.get(k);
                    Dd1380Sheet sheet = Dd1380Export.sheet(Dd1380Export.plugin, Dd1380Export.form(c, "", false, lang));
                    for (int i = 0; i < sheet.pageCount(); i++) {
                        PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(Math.round(w), Math.round(h), ++pages).create());
                        Canvas cv = page.getCanvas();
                        cv.translate(Dd1380Sheet.offsetX(a4), 0f);
                        sheet.draw(i, new Dd1380Export.AndroidPainter(Dd1380Export.plugin, cv));
                        doc.finishPage(page);
                    }
                    if ((k + 1) % 25 == 0) peak();
                    if ((k + 1) % 100 == 0 || k + 1 == cards.size())
                        Log.i(TAG, "b0 drawn " + (k + 1) + " cards, " + pages + " pages, " + (SystemClock.uptimeMillis() - t0) + " ms; " + mem());
                }
                long t1 = SystemClock.uptimeMillis();
                try (OutputStream o = new BufferedOutputStream(new FileOutputStream(file), 1 << 16)) { doc.writeTo(o); }
                Log.i(TAG, "b0 writeTo " + file.length() + " bytes (" + (file.length() / Math.max(1, pages)) + " per page) in "
                        + (SystemClock.uptimeMillis() - t1) + " ms; " + mem());
            } finally {
                doc.close();
            }
            Log.i(TAG, "b0 closed; " + mem());
            if (plain) {
                // The batch path: PdfText.plain from the file to a new file, which replaces it when
                // the text layer changed; keep=true keeps the rewritten file.
                long t2 = SystemClock.uptimeMillis();
                peak();
                File again = new File(dir, file.getName() + ".plain");
                try {
                    boolean changed = PdfText.plain(file, again);
                    peak();
                    if (changed && !(file.delete() && again.renameTo(file))) throw new IllegalStateException("could not replace " + file);
                    Log.i(TAG, "b0 plain " + (changed ? file.length() + " bytes" : "unchanged") + " in " + (SystemClock.uptimeMillis() - t2) + " ms; " + mem());
                } catch (OutOfMemoryError e) {
                    again.delete();
                    Log.w(TAG, "b0 plain ran out of memory after " + (SystemClock.uptimeMillis() - t2) + " ms; " + mem());
                }
            }
        } else {
            boolean png = "png".equals(fmt);
            File file = new File(dir, "DD1380-B0-" + cards.size() + suffix + (png ? "-png" : "-jpg") + ".zip");
            result = file;
            Bitmap b = null;
            try (ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(file), 1 << 16))) {
                z.setLevel(0);
                for (int k = 0; k < cards.size(); k++) {
                    Casualty c = cards.get(k);
                    Dd1380Sheet sheet = Dd1380Export.sheet(Dd1380Export.plugin, Dd1380Export.form(c, "", false, lang));
                    for (int i = 0; i < sheet.pageCount(); i++) {
                        b = Dd1380Export.bitmap(Dd1380Export.plugin, sheet, i, Dd1380Export.DPI);
                        z.putNextEntry(new ZipEntry(String.format(java.util.Locale.US, "%04d-p%d.%s", k + 1, i + 1, png ? "png" : "jpg")));
                        b.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, png ? 100 : Dd1380Export.JPEG_QUALITY, z);
                        z.closeEntry();
                        b.recycle();
                        pages++;
                    }
                    if ((k + 1) % 25 == 0) peak();
                    if ((k + 1) % 100 == 0 || k + 1 == cards.size())
                        Log.i(TAG, "b0 drawn " + (k + 1) + " cards, " + pages + " images, " + (SystemClock.uptimeMillis() - t0) + " ms; " + mem());
                }
            }
            Log.i(TAG, "b0 zip " + file.length() + " bytes (" + (file.length() / Math.max(1, pages)) + " per image); " + mem());
        }
        peak();
        Log.i(TAG, "b0 done " + cards.size() + " cards, " + pages + " pages in " + (SystemClock.uptimeMillis() - t0) + " ms");
        return result;
    }
}
