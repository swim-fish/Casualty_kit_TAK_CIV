package io.github.vipersq.casualtykit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import org.junit.jupiter.api.Test;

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
     * object header at a line start: every object is found once and the offsets stay right.
     */
    @Test void aLongPdfWithObjectLikeStreamDataIsWrittenRight() throws Exception {
        byte[] z = deflate(MAP.getBytes(StandardCharsets.ISO_8859_1));
        int pages = 3000;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int size = 4 + 2 * pages;
        int[] at = new int[size];
        write(out, "%PDF-1.4\n%\u00d3\u00eb\u00e9\u00e1\n");
        at[1] = out.size(); write(out, "1 0 obj\n<</Producer (Skia/PDF m148)>>\nendobj\n");
        at[2] = out.size(); write(out, "2 0 obj\n<</Type /Font /Subtype /Type0 /ToUnicode 3 0 R>>\nendobj\n");
        at[3] = out.size(); write(out, "3 0 obj\n<</Filter /FlateDecode\n/Length " + z.length + ">> stream\n");
        out.write(z, 0, z.length); write(out, "\nendstream\nendobj\n");
        for (int p = 0; p < pages; p++) {
            int c = 4 + 2 * p, g = c + 1;
            String data = "BT /F1 9 Tf (x) Tj ET\n" + (size + 7) + " 0 obj\nq Q\n";
            at[c] = out.size(); write(out, c + " 0 obj\n<</Length " + data.length() + ">> stream\n" + data + "\nendstream\nendobj\n");
            at[g] = out.size(); write(out, g + " 0 obj\n<</Type /Page /Contents " + c + " 0 R>>\nendobj\n");
        }
        int x = out.size();
        StringBuilder sb = new StringBuilder("xref\n0 ").append(size).append("\n0000000000 65535 f \n");
        for (int i = 1; i < size; i++) sb.append(String.format(Locale.US, "%010d 00000 n \n", at[i]));
        sb.append("trailer\n<</Size ").append(size).append("\n/Root 1 0 R>>\nstartxref\n").append(x).append("\n%%EOF\n");
        write(out, sb.toString());

        byte[] again = PdfText.plain(out.toByteArray());
        checkOffsets(again);
        String s = new String(again, StandardCharsets.ISO_8859_1);
        int xref = s.lastIndexOf("\nxref\n");
        Matcher m = Pattern.compile("(\\d{10}) 00000 n ").matcher(s.substring(xref));
        int n = 0;
        while (m.find()) n++;
        assertEquals(size - 1, n);
        assertFalse(s.contains("\n" + (size + 7) + " 0 obj\nq Q\nendobj"));
        assertTrue(s.contains("/Size " + size));
    }

    @Test void aPdfThatNeedsNothingIsLeftAlone() {
        byte[] in = pdf(MAP.replace("2F29", "5C0F").replace("<10> <12> <2F8E>", "<10> <12> <0041>"));
        assertSame(in, PdfText.plain(in));
        byte[] notPdf = "hello".getBytes(StandardCharsets.ISO_8859_1);
        assertSame(notPdf, PdfText.plain(notPdf));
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
