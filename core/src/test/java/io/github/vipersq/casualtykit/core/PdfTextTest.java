package io.github.vipersq.casualtykit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PdfTextTest {

    static final String MAP = "/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n"
            + "/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n1 begincodespacerange\n<00> <FF>\nendcodespacerange\n"
            + "2 beginbfchar\n<76> <2F29>\n<77> <8840>\nendbfchar\n1 beginbfrange\n<10> <12> <2F8E>\nendbfrange\n"
            + "endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n";

    /** A small PDF laid out as Android's writer lays it out, with one compressed ToUnicode map. */
    static byte[] pdf(String cmap) {
        byte[] z = deflate(cmap.getBytes(StandardCharsets.ISO_8859_1));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int[] at = new int[5];
        write(out, "%PDF-1.4\n%\u00d3\u00eb\u00e9\u00e1\n");
        at[1] = out.size(); write(out, "1 0 obj\n<</Producer (Skia/PDF m148)>>\nendobj\n");
        at[2] = out.size(); write(out, "2 0 obj\n<</Type /Font /Subtype /Type0 /ToUnicode 3 0 R>>\nendobj\n");
        at[3] = out.size(); write(out, "3 0 obj\n<</Filter /FlateDecode\n/Length " + z.length + ">> stream\n");
        out.write(z, 0, z.length); write(out, "\nendstream\nendobj\n");
        at[4] = out.size(); write(out, "4 0 obj\n<</Type /Catalog>>\nendobj\n");
        int x = out.size();
        StringBuilder sb = new StringBuilder("xref\n0 5\n0000000000 65535 f \n");
        for (int i = 1; i < 5; i++) sb.append(String.format(Locale.US, "%010d 00000 n \n", at[i]));
        sb.append("trailer\n<</Size 5\n/Root 4 0 R\n/Info 1 0 R>>\nstartxref\n").append(x).append("\n%%EOF\n");
        write(out, sb.toString());
        return out.toByteArray();
    }

    @Test void radicalsInAToUnicodeMapBecomeTheIdeographs() throws Exception {
        String again = PdfText.plainMap(MAP);
        assertTrue(again.contains("<76> <5C0F>"), again);    // 小 instead of the radical
        assertTrue(again.contains("<77> <8840>"), again);    // left as it was
        assertTrue(again.contains("<10> <8840>"), again);    // 血 out of the range
        assertTrue(again.contains("<11> <2F8F>") || again.contains("<11> <884C>"), again);
        assertFalse(again.matches("(?s).*<2F29>.*"), again);
        assertTrue(again.startsWith(MAP.substring(0, MAP.indexOf("endcodespacerange"))));
        assertTrue(again.endsWith("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n"));
        assertNull(PdfText.plainMap(MAP.replace("2F29", "5C0F").replace("<10> <12> <2F8E>", "<10> <12> <0041>")));
    }

    @Test void thePdfIsWrittenAgainWithItsOffsetsRight() throws Exception {
        byte[] in = pdf(MAP);
        byte[] out = PdfText.plain(in);
        assertNotSame(in, out);
        checkOffsets(out);
        String s = new String(out, StandardCharsets.ISO_8859_1);
        Matcher m = Pattern.compile("3 0 obj\n<</Filter /FlateDecode\n/Length (\\d+)>> stream\n").matcher(s);
        assertTrue(m.find());
        int len = Integer.parseInt(m.group(1));
        String cmap = new String(inflate(java.util.Arrays.copyOfRange(out, m.end(), m.end() + len)), StandardCharsets.ISO_8859_1);
        assertTrue(cmap.contains("<76> <5C0F>"), cmap);
        assertEquals("\nendstream", s.substring(m.end() + len, m.end() + len + 10));
        assertTrue(s.contains("/Root 4 0 R"));
    }

    /**
     * Many pages, each a content stream and a page object, with stream data that looks like an
     * object header at a line start; {@code pad} more bytes of data per stream.
     */
    static byte[] longPdf(int pages, int pad) {
        byte[] z = deflate(MAP.getBytes(StandardCharsets.ISO_8859_1));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int size = 4 + 2 * pages;
        int[] at = new int[size];
        StringBuilder filler = new StringBuilder();
        while (filler.length() < pad) filler.append("0.5 w 10 20 m 30 40 l S\n");
        write(out, "%PDF-1.4\n%\u00d3\u00eb\u00e9\u00e1\n");
        at[1] = out.size(); write(out, "1 0 obj\n<</Producer (Skia/PDF m148)>>\nendobj\n");
        at[2] = out.size(); write(out, "2 0 obj\n<</Type /Font /Subtype /Type0 /ToUnicode 3 0 R>>\nendobj\n");
        at[3] = out.size(); write(out, "3 0 obj\n<</Filter /FlateDecode\n/Length " + z.length + ">> stream\n");
        out.write(z, 0, z.length); write(out, "\nendstream\nendobj\n");
        for (int p = 0; p < pages; p++) {
            int c = 4 + 2 * p, g = c + 1;
            String data = "BT /F1 9 Tf (x) Tj ET\n" + (size + 7) + " 0 obj\nq Q\nendobj\n" + filler;
            at[c] = out.size(); write(out, c + " 0 obj\n<</Length " + data.length() + ">> stream\n" + data + "\nendstream\nendobj\n");
            at[g] = out.size(); write(out, g + " 0 obj\n<</Type /Page /Contents " + c + " 0 R>>\nendobj\n");
        }
        int x = out.size();
        StringBuilder sb = new StringBuilder("xref\n0 ").append(size).append("\n0000000000 65535 f \n");
        for (int i = 1; i < size; i++) sb.append(String.format(Locale.US, "%010d 00000 n \n", at[i]));
        sb.append("trailer\n<</Size ").append(size).append("\n/Root 1 0 R>>\nstartxref\n").append(x).append("\n%%EOF\n");
        write(out, sb.toString());
        return out.toByteArray();
    }

    /** Every object is found once and the offsets stay right, even with object-like stream data. */
    @Test void aLongPdfWithObjectLikeStreamDataIsWrittenRight() throws Exception {
        int pages = 3000, size = 4 + 2 * pages;
        byte[] again = PdfText.plain(longPdf(pages, 0));
        checkOffsets(again);
        String s = new String(again, StandardCharsets.ISO_8859_1);
        int xref = s.lastIndexOf("\nxref\n");
        Matcher m = Pattern.compile("(\\d{10}) 00000 n ").matcher(s.substring(xref));
        int n = 0;
        while (m.find()) n++;
        assertEquals(size - 1, n);
        assertTrue(s.contains("/Size " + size));
        assertTrue(s.contains("\n" + (size + 7) + " 0 obj\nq Q\nendobj\n"), "stream data kept as it was");
    }

    /** The file pass writes the same bytes as the in-memory one, and nothing when nothing changes. */
    @Test void theFilePassMatchesTheArrayPass(@TempDir Path dir) throws Exception {
        for (byte[] in : new byte[][] { pdf(MAP), longPdf(500, 200) }) {
            File src = dir.resolve("in.pdf").toFile(), dst = dir.resolve("out.pdf").toFile();
            Files.write(src.toPath(), in);
            assertTrue(PdfText.plain(src, dst));
            assertArrayEquals(PdfText.plain(in), Files.readAllBytes(dst.toPath()));
            assertTrue(dst.delete());
        }
        File same = dir.resolve("same.pdf").toFile(), none = dir.resolve("none.pdf").toFile();
        Files.write(same.toPath(), pdf(MAP.replace("2F29", "5C0F").replace("<10> <12> <2F8E>", "<10> <12> <0041>")));
        assertFalse(PdfText.plain(same, none));
        assertFalse(none.exists());
        Files.write(same.toPath(), "hello".getBytes(StandardCharsets.ISO_8859_1));
        assertFalse(PdfText.plain(same, none));
        assertFalse(none.exists());
    }

    /** An indirect stream length is not followed: the file is left as it is. */
    @Test void anIndirectLengthLeavesTheFileAlone() {
        byte[] in = new String(pdf(MAP), StandardCharsets.ISO_8859_1).replaceFirst("/Length (\\d+)>>", "/Length 9 0 R>>")
                .getBytes(StandardCharsets.ISO_8859_1);
        assertSame(in, PdfText.plain(in));
    }

    /** A 40 MB file goes through with little heap: only the ToUnicode objects are held. */
    @Test void aLargeFileNeedsLittleHeap(@TempDir Path dir) throws Exception {
        File src = dir.resolve("big.pdf").toFile(), dst = dir.resolve("big-out.pdf").toFile();
        Files.write(src.toPath(), longPdf(4000, 10_000));
        assertTrue(src.length() > 40_000_000L, "size " + src.length());
        long before = Dd1380BatchTest.used();
        long t0 = System.nanoTime();
        Runtime r = Runtime.getRuntime();
        long[] peak = { 0 };
        Thread watch = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                peak[0] = Math.max(peak[0], r.totalMemory() - r.freeMemory());
                try { Thread.sleep(2); } catch (InterruptedException e) { return; }
            }
        });
        watch.start();
        assertTrue(PdfText.plain(src, dst));
        watch.interrupt();
        watch.join();
        long ms = (System.nanoTime() - t0) / 1_000_000;
        System.out.println("file pass, " + src.length() / 1_000_000 + " MB: " + ms + " ms, heap peak +" + (peak[0] - before) / 1_000_000 + " MB");
        assertTrue(peak[0] - before < 64_000_000L, "heap grew by " + (peak[0] - before));
        checkOffsets(Files.readAllBytes(dst.toPath()));
        assertEquals(src.length() - Files.size(dst.toPath()) < 1_000 && src.length() - Files.size(dst.toPath()) > -1_000, true);
    }

    @Test void aPdfThatNeedsNothingIsLeftAlone() {
        byte[] in = pdf(MAP.replace("2F29", "5C0F").replace("<10> <12> <2F8E>", "<10> <12> <0041>"));
        assertSame(in, PdfText.plain(in));
        byte[] notPdf = "hello".getBytes(StandardCharsets.ISO_8859_1);
        assertSame(notPdf, PdfText.plain(notPdf));
    }

    @Test void oversizedFlateCMapIsLeftAloneWithoutOom() {
        byte[] bomb = new byte[PdfText.MAX_CMAP_BYTES + 4096];
        byte[] compressed = deflate(bomb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, "%PDF-1.4\n1 0 obj\n<< /ToUnicode 2 0 R >>\nendobj\n2 0 obj\n<< /Filter /FlateDecode /Length " + compressed.length + " >>\nstream\n");
        out.write(compressed, 0, compressed.length);
        write(out, "\nendstream\nendobj\nxref\n0 3\n0000000000 65535 f \n0000000009 00000 n \n0000000050 00000 n \ntrailer\n<< /Size 3 >>\nstartxref\n0\n%%EOF\n");
        byte[] in = out.toByteArray();
        assertSame(in, PdfText.plain(in));
    }

    /** A zh-TW export from the phone, when the device-test evidence is on this machine. */
    @Test void aPhoneExportCopiesAsPlainText() throws Exception {
        File f = new File("../build/e2e/dd1380/zh-run1/card/zh/DD1380-CAS-ZH01-20261219-031847Z.pdf");
        if (!f.isFile()) return;
        byte[] out = PdfText.plain(Files.readAllBytes(f.toPath()));
        checkOffsets(out);
        File dir = new File("build/pdftext");
        dir.mkdirs();
        Files.write(new File(dir, "zh-export.pdf").toPath(), out);
    }

    static void checkOffsets(byte[] pdf) {
        String s = new String(pdf, StandardCharsets.ISO_8859_1);
        int sx = s.lastIndexOf("startxref\n");
        int x = Integer.parseInt(s.substring(sx + 10, s.indexOf('\n', sx + 10)).trim());
        assertTrue(s.startsWith("xref\n", x));
        Matcher m = Pattern.compile("(\\d{10}) 00000 n ").matcher(s.substring(x, sx));
        int n = 0;
        while (m.find()) {
            int at = Integer.parseInt(m.group(1));
            assertTrue(s.substring(at, at + 20).matches("(?s)\\d+ 0 obj\\b.*"), "object at " + at);
            n++;
        }
        assertTrue(n > 0);
    }

    static void write(ByteArrayOutputStream out, String s) { byte[] b = s.getBytes(StandardCharsets.ISO_8859_1); out.write(b, 0, b.length); }

    static byte[] deflate(byte[] b) {
        Deflater d = new Deflater(); d.setInput(b); d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buf = new byte[4096];
        while (!d.finished()) out.write(buf, 0, d.deflate(buf));
        return out.toByteArray();
    }

    static byte[] inflate(byte[] b) throws Exception {
        Inflater i = new Inflater(); i.setInput(b);
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buf = new byte[4096];
        while (!i.finished()) { int n = i.inflate(buf); if (n == 0 && i.needsInput()) break; out.write(buf, 0, n); }
        return out.toByteArray();
    }
}
