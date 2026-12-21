package io.github.vipersq.casualtykit.core;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Makes the text of a PDF copy and search as the ideographs it shows.
 *
 * <p>CJK fonts draw a Kangxi radical (U+2F00–U+2FDF) or a compatibility ideograph
 * (U+F900–U+FAFF) with the same glyph as the ideograph it stands for, and Android's PDF writer
 * may name the radical in a font's ToUnicode map: 小 then copies as U+2F29. {@link #plain}
 * rewrites those maps to the unified ideograph (NFKC) and writes the file again with a new
 * cross-reference table. Only classic PDFs (an {@code xref} table, no object streams, direct
 * stream lengths), as Android writes them, are changed; anything else is left as it is.
 *
 * <p>The file is read once from start to end, object by object, stream data skipped by its
 * length, and written by copying byte ranges: only the ToUnicode objects are held in memory, so
 * {@link #plain(File, File)} needs about as much heap for a 40 MB file as for a small one.
 */
public final class PdfText {
    private PdfText() {}

    private static final Pattern BFCHAR = Pattern.compile("beginbfchar(.*?)endbfchar", Pattern.DOTALL);
    private static final Pattern BFRANGE = Pattern.compile("beginbfrange(.*?)endbfrange", Pattern.DOTALL);
    private static final Pattern PAIR = Pattern.compile("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>");
    private static final Pattern TRIPLE = Pattern.compile("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>");
    private static final Pattern LENGTH = Pattern.compile("/Length (\\d+)");
    private static final Pattern TO_UNICODE = Pattern.compile("/ToUnicode (\\d+) 0 R");
    private static final Pattern INDIRECT = Pattern.compile("(?s)\\s+\\d+\\s+R\\b.*");

    /** {@code pdf} with every ToUnicode map naming unified ideographs; the same array when none needs it. */
    public static byte[] plain(byte[] pdf) {
        try {
            Src s = new ArraySrc(pdf);
            Scan scan = scan(s);
            if (scan == null) return pdf;
            ByteArrayOutputStream out = new ByteArrayOutputStream(pdf.length + 1024);
            write(s, scan, out);
            return out.toByteArray();
        } catch (IOException | RuntimeException | DataFormatException e) {
            return pdf;
        }
    }

    /**
     * Writes {@code in} again to {@code out} with every ToUnicode map naming unified ideographs.
     * Returns false, and leaves no {@code out}, when nothing needs to change or the file is not one
     * this can rewrite; the caller then keeps {@code in}.
     */
    public static boolean plain(File in, File out) throws IOException {
        try (FileSrc s = new FileSrc(in)) {
            Scan scan = scan(s);
            if (scan == null) return false;
            boolean done = false;
            try (OutputStream o = new BufferedOutputStream(new FileOutputStream(out), 1 << 16)) {
                write(s, scan, o);
                done = true;
            } finally {
                if (!done) out.delete();
            }
            return true;
        } catch (RuntimeException | DataFormatException e) {
            out.delete();
            return false;
        }
    }

    /** What a rewrite needs: the objects in file order, the new ToUnicode objects, the trailer. */
    private static final class Scan {
        final List<long[]> spans = new ArrayList<>();
        final List<Integer> nums = new ArrayList<>();
        final Map<Integer, byte[]> again = new HashMap<>();
        long trailer, startxref;
    }

    private static final byte[] OBJ = ascii(" 0 obj"), ENDOBJ = ascii("endobj"), STREAM = ascii("stream\n"),
            XREF = ascii("\nxref\n"), TRAILER = ascii("trailer"), STARTXREF = ascii("startxref"), PDF = ascii("%PDF-");

    /** Reads the objects once; null when the file is left as it is. */
    private static Scan scan(Src s) throws IOException, DataFormatException {
        long n = s.length();
        if (n < PDF.length || indexOf(s, PDF, 0, PDF.length) != 0) return null;
        long xref = lastIndexOf(s, XREF);
        if (xref < 0) return null;
        Scan scan = new Scan();
        scan.trailer = indexOf(s, TRAILER, xref, n);
        if (scan.trailer < 0) return null;
        scan.startxref = indexOf(s, STARTXREF, scan.trailer, n);
        if (scan.startxref < 0) return null;

        // Objects in file order, each from "N 0 obj" at a line start to its "endobj". Stream data
        // is skipped by its length, so a header-like line inside it is never taken for an object.
        Set<Integer> maps = new HashSet<>();
        long at = 0;
        while (true) {
            long start = nextHeader(s, at, xref);
            if (start < 0) break;
            int num = number(s, start);
            long endobj = indexOf(s, ENDOBJ, start, n);
            if (endobj < 0) return null;
            long stream = indexOf(s, STREAM, start, endobj);
            long dictEnd = stream >= 0 ? stream : endobj;
            byte[] dict = s.slice(start, dictEnd);
            String d = new String(dict, StandardCharsets.ISO_8859_1);
            if (d.contains("/ObjStm") || d.contains("/XRef")) return null;
            if (d.contains("/ToUnicode "))
                for (Matcher r = TO_UNICODE.matcher(d); r.find(); ) maps.add(Integer.parseInt(r.group(1)));
            if (stream >= 0) {
                Matcher l = LENGTH.matcher(d);
                if (!l.find()) return null;
                // An indirect length ("/Length 12 0 R") is not followed.
                if (INDIRECT.matcher(d.substring(l.end())).matches()) return null;
                endobj = indexOf(s, ENDOBJ, stream + STREAM.length + Long.parseLong(l.group(1)), n);
                if (endobj < 0) return null;
            }
            long end = endobj + ENDOBJ.length;
            if (end < n && s.at(end) == '\r') end++;
            if (end < n && s.at(end) == '\n') end++;
            scan.spans.add(new long[] { start, end });
            scan.nums.add(num);
            at = end;
        }
        if (scan.spans.isEmpty() || maps.isEmpty()) return null;
        for (int i = 0; i < scan.spans.size(); i++) {
            if (!maps.contains(scan.nums.get(i))) continue;
            long[] sp = scan.spans.get(i);
            byte[] again = rewriteMap(s.slice(sp[0], sp[1]));
            if (again != null) scan.again.put(i, again);
        }
        return scan.again.isEmpty() ? null : scan;
    }

    /** The copy with the new ToUnicode objects and a new cross-reference table. */
    private static void write(Src s, Scan scan, OutputStream out) throws IOException {
        long pos = 0;
        long head = scan.spans.get(0)[0];
        s.copy(0, head, out);
        pos += head;
        TreeMap<Integer, Long> at = new TreeMap<>();
        for (int i = 0; i < scan.spans.size(); i++) {
            at.put(scan.nums.get(i), pos);
            long[] sp = scan.spans.get(i);
            byte[] again = scan.again.get(i);
            if (again != null) { out.write(again); pos += again.length; }
            else { s.copy(sp[0], sp[1], out); pos += sp[1] - sp[0]; }
        }
        int size = at.isEmpty() ? 1 : at.lastKey() + 1;
        StringBuilder x = new StringBuilder("xref\n0 ").append(size).append("\n0000000000 65535 f \n");
        for (int k = 1; k < size; k++) {
            Long o = at.get(k);
            x.append(o == null ? "0000000000 65535 f \n" : String.format(Locale.US, "%010d 00000 n \n", o));
            if (x.length() > 1 << 16) { out.write(x.toString().getBytes(StandardCharsets.ISO_8859_1)); x.setLength(0); }
        }
        x.append(new String(s.slice(scan.trailer, scan.startxref), StandardCharsets.ISO_8859_1));
        x.append("startxref\n").append(pos).append("\n%%EOF\n");
        out.write(x.toString().getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    /** The next "N 0 obj" that starts a line, at or after {@code from} and before {@code to}; -1 for none. */
    private static long nextHeader(Src s, long from, long to) throws IOException {
        for (long i = indexOf(s, OBJ, from, to); i >= 0; i = indexOf(s, OBJ, i + 1, to)) {
            long d = i;
            while (d > from && isDigit(s.at(d - 1))) d--;
            if (d == i) continue;
            if (d > 0 && s.at(d - 1) != '\n' && s.at(d - 1) != '\r') continue;
            long after = i + OBJ.length;
            if (after < s.length() && isWord(s.at(after))) continue;
            return d;
        }
        return -1;
    }

    private static int number(Src s, long start) throws IOException {
        int v = 0;
        for (long i = start; isDigit(s.at(i)); i++) v = v * 10 + (s.at(i) - '0');
        return v;
    }

    private static boolean isDigit(int b) { return b >= '0' && b <= '9'; }

    private static boolean isWord(int b) { return isDigit(b) || b == '_' || (b >= 'A' && b <= 'Z') || (b >= 'a' && b <= 'z'); }

    /** First {@code t} starting in [from, to), or -1. */
    private static long indexOf(Src s, byte[] t, long from, long to) throws IOException {
        long last = Math.min(to, s.length() - t.length + 1);
        for (long i = from; i < last; i++) {
            if (s.at(i) != (t[0] & 0xFF)) continue;
            int k = 1;
            while (k < t.length && s.at(i + k) == (t[k] & 0xFF)) k++;
            if (k == t.length) return i;
        }
        return -1;
    }

    private static long lastIndexOf(Src s, byte[] t) throws IOException {
        for (long i = s.length() - t.length; i >= 0; i--) {
            int k = 0;
            while (k < t.length && s.at(i + k) == (t[k] & 0xFF)) k++;
            if (k == t.length) return i;
        }
        return -1;
    }

    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.ISO_8859_1); }

    /** The bytes of a PDF, read by position. */
    private interface Src {
        long length();
        /** The byte at {@code i}, 0..255. */
        int at(long i) throws IOException;
        byte[] slice(long from, long to) throws IOException;
        void copy(long from, long to, OutputStream out) throws IOException;
    }

    private static final class ArraySrc implements Src {
        final byte[] b;
        ArraySrc(byte[] b) { this.b = b; }
        @Override public long length() { return b.length; }
        @Override public int at(long i) { return b[(int) i] & 0xFF; }
        @Override public byte[] slice(long from, long to) { return java.util.Arrays.copyOfRange(b, (int) from, (int) to); }
        @Override public void copy(long from, long to, OutputStream out) throws IOException { out.write(b, (int) from, (int) (to - from)); }
    }

    /** A file read through one 64 KB window that moves as the reading goes on. */
    private static final class FileSrc implements Src, Closeable {
        final RandomAccessFile f;
        final long len;
        final byte[] buf = new byte[1 << 16], chunk = new byte[1 << 16];
        long bufStart = -1;
        int bufLen;

        FileSrc(File file) throws IOException { f = new RandomAccessFile(file, "r"); len = f.length(); }

        @Override public long length() { return len; }

        @Override public int at(long i) throws IOException {
            if (i < bufStart || i >= bufStart + bufLen) {
                bufStart = i >= buf.length / 4 ? i - buf.length / 4 : 0;
                f.seek(bufStart);
                bufLen = Math.max(0, f.read(buf, 0, buf.length));
                if (i >= bufStart + bufLen) throw new IOException("read past the end at " + i);
            }
            return buf[(int) (i - bufStart)] & 0xFF;
        }

        @Override public byte[] slice(long from, long to) throws IOException {
            byte[] out = new byte[(int) (to - from)];
            if (from >= bufStart && to <= bufStart + bufLen) {
                System.arraycopy(buf, (int) (from - bufStart), out, 0, out.length);
            } else {
                f.seek(from);
                f.readFully(out);
            }
            return out;
        }

        @Override public void copy(long from, long to, OutputStream out) throws IOException {
            if (from >= bufStart && to <= bufStart + bufLen) { out.write(buf, (int) (from - bufStart), (int) (to - from)); return; }
            f.seek(from);
            for (long left = to - from; left > 0; ) {
                int k = f.read(chunk, 0, (int) Math.min(chunk.length, left));
                if (k < 0) throw new IOException("short read");
                out.write(chunk, 0, k);
                left -= k;
            }
        }

        @Override public void close() throws IOException { f.close(); }
    }

    /** The ToUnicode stream object again with plain ideographs, or null when it needs no change. */
    private static byte[] rewriteMap(byte[] obj) throws DataFormatException {
        String o = new String(obj, StandardCharsets.ISO_8859_1);
        int st = o.indexOf("stream\n");
        Matcher l = LENGTH.matcher(o.substring(0, Math.max(st, 0)));
        if (st < 0 || !l.find()) return null;
        int len = Integer.parseInt(l.group(1));
        boolean flate = o.substring(0, st).contains("/FlateDecode");
        byte[] raw = java.util.Arrays.copyOfRange(obj, st + 7, st + 7 + len);
        String cmap = new String(flate ? inflate(raw) : raw, StandardCharsets.ISO_8859_1);
        String again = plainMap(cmap);
        if (again == null) return null;
        byte[] data = again.getBytes(StandardCharsets.ISO_8859_1);
        if (flate) data = deflate(data);
        String dict = o.substring(0, st);
        dict = dict.substring(0, l.start()) + "/Length " + data.length + dict.substring(l.end());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] d = dict.getBytes(StandardCharsets.ISO_8859_1);
        out.write(d, 0, d.length);
        byte[] h = "stream\n".getBytes(StandardCharsets.ISO_8859_1);
        out.write(h, 0, h.length);
        out.write(data, 0, data.length);
        byte[] t = o.substring(st + 7 + len).getBytes(StandardCharsets.ISO_8859_1);
        out.write(t, 0, t.length);
        return out.toByteArray();
    }

    /** A ToUnicode CMap naming unified ideographs, or null when it names none of the others. */
    static String plainMap(String cmap) {
        Map<Integer, String> glyphs = new TreeMap<>();
        int width = 4;
        for (Matcher b = BFCHAR.matcher(cmap); b.find(); )
            for (Matcher p = PAIR.matcher(b.group(1)); p.find(); ) {
                width = p.group(1).length();
                glyphs.put(Integer.parseInt(p.group(1), 16), text(p.group(2)));
            }
        for (Matcher b = BFRANGE.matcher(cmap); b.find(); )
            for (Matcher p = TRIPLE.matcher(b.group(1)); p.find(); ) {
                width = p.group(1).length();
                int a = Integer.parseInt(p.group(1), 16), z = Integer.parseInt(p.group(2), 16);
                int u = Integer.parseInt(p.group(3), 16);
                for (int g = a; g <= z; g++) glyphs.put(g, new String(Character.toChars(u + g - a)));
            }
        boolean any = false;
        for (Map.Entry<Integer, String> e : glyphs.entrySet()) {
            String t = e.getValue();
            if (t.length() == 1 && odd(t.charAt(0))) { e.setValue(Normalizer.normalize(t, Normalizer.Form.NFKC)); any = true; }
        }
        if (!any) return null;
        int head = cmap.indexOf("endcodespacerange");
        int tail = cmap.indexOf("endcmap");
        if (head < 0 || tail < 0) return null;
        StringBuilder sb = new StringBuilder(cmap.substring(0, head + "endcodespacerange".length())).append('\n');
        List<Map.Entry<Integer, String>> all = new ArrayList<>(glyphs.entrySet());
        for (int i = 0; i < all.size(); i += 100) {
            List<Map.Entry<Integer, String>> chunk = all.subList(i, Math.min(all.size(), i + 100));
            sb.append(chunk.size()).append(" beginbfchar\n");
            for (Map.Entry<Integer, String> e : chunk)
                sb.append('<').append(hex(e.getKey(), width)).append("> <").append(utf16(e.getValue())).append(">\n");
            sb.append("endbfchar\n");
        }
        return sb.append(cmap.substring(tail)).toString();
    }

    static boolean odd(char c) { return (c >= 0x2F00 && c <= 0x2FDF) || (c >= 0xF900 && c <= 0xFAFF); }

    private static String text(String hex) {
        if (hex.length() % 4 != 0) return new String(Character.toChars(Integer.parseInt(hex, 16)));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < hex.length(); i += 4) sb.append((char) Integer.parseInt(hex.substring(i, i + 4), 16));
        return sb.toString();
    }

    private static String utf16(String t) {
        StringBuilder sb = new StringBuilder();
        for (char c : t.toCharArray()) sb.append(hex(c, 4));
        return sb.toString();
    }

    private static String hex(int v, int width) {
        String h = Integer.toHexString(v).toUpperCase(Locale.US);
        while (h.length() < width) h = "0" + h;
        return h;
    }

    /** Upper bound on a decompressed ToUnicode CMap stream (typically a few KB). */
    static final int MAX_CMAP_BYTES = 16 * 1024 * 1024;

    private static byte[] inflate(byte[] b) throws DataFormatException {
        Inflater inf = new Inflater();
        try {
            inf.setInput(b);
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(MAX_CMAP_BYTES, b.length * 4));
            byte[] buf = new byte[4096];
            int total = 0;
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break;
                total += n;
                if (total > MAX_CMAP_BYTES) throw new DataFormatException("stream exceeds " + MAX_CMAP_BYTES + " bytes");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            inf.end();
        }
    }

    private static byte[] deflate(byte[] b) {
        Deflater def = new Deflater();
        try {
            def.setInput(b);
            def.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(b.length);
            byte[] buf = new byte[4096];
            while (!def.finished()) out.write(buf, 0, def.deflate(buf));
            return out.toByteArray();
        } finally {
            def.end();
        }
    }
}
