package io.github.vipersq.casualtykit.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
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
 * cross-reference table. Only classic PDFs (an {@code xref} table, no object streams), as
 * Android writes them, are changed; anything else is returned as it is.
 */
public final class PdfText {
    private PdfText() {}

    private static final Pattern OBJ = Pattern.compile("(?m)^(\\d+) 0 obj\\b");
    private static final Pattern TO_UNICODE = Pattern.compile("/ToUnicode (\\d+) 0 R");
    private static final Pattern LENGTH = Pattern.compile("/Length (\\d+)");
    private static final Pattern BFCHAR = Pattern.compile("beginbfchar(.*?)endbfchar", Pattern.DOTALL);
    private static final Pattern BFRANGE = Pattern.compile("beginbfrange(.*?)endbfrange", Pattern.DOTALL);
    private static final Pattern PAIR = Pattern.compile("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>");
    private static final Pattern TRIPLE = Pattern.compile("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>");

    /** {@code pdf} with every ToUnicode map naming unified ideographs; the same bytes when none needs it. */
    public static byte[] plain(byte[] pdf) {
        try {
            String s = new String(pdf, StandardCharsets.ISO_8859_1);
            if (s.contains("/ObjStm") || s.contains("/XRef") || !s.startsWith("%PDF-")) return pdf;
            Set<String> maps = new HashSet<>();
            for (Matcher m = TO_UNICODE.matcher(s); m.find(); ) maps.add(m.group(1));
            if (maps.isEmpty()) return pdf;
            int xref = s.lastIndexOf("\nxref\n");
            int trailer = s.indexOf("trailer", xref);
            if (xref < 0 || trailer < 0) return pdf;

            // Objects in file order, each from "N 0 obj" to its "endobj". One pass of one matcher:
            // find(int) resets it, and on Android a reset copies the whole file again, which made
            // this loop quadratic in the file size. A match inside an object already read (stream
            // data) is skipped.
            List<int[]> spans = new ArrayList<>();
            List<String> nums = new ArrayList<>();
            Matcher m = OBJ.matcher(s);
            int from = 0;
            while (m.find() && m.start() < xref) {
                if (m.start() < from) continue;
                int end = endOf(s, m.start());
                if (end < 0) return pdf;
                spans.add(new int[] { m.start(), end });
                nums.add(m.group(1));
                from = end;
            }
            boolean changed = false;
            byte[][] objs = new byte[spans.size()][];
            for (int i = 0; i < spans.size(); i++) {
                int a = spans.get(i)[0], b = spans.get(i)[1];
                byte[] obj = java.util.Arrays.copyOfRange(pdf, a, b);
                if (maps.contains(nums.get(i))) {
                    byte[] again = rewriteMap(obj);
                    if (again != null) { obj = again; changed = true; }
                }
                objs[i] = obj;
            }
            if (!changed) return pdf;

            ByteArrayOutputStream out = new ByteArrayOutputStream(pdf.length + 1024);
            int head = spans.get(0)[0];
            out.write(pdf, 0, head);
            Map<Integer, Integer> at = new TreeMap<>();
            for (int i = 0; i < objs.length; i++) {
                at.put(Integer.parseInt(nums.get(i)), out.size());
                out.write(objs[i], 0, objs[i].length);
            }
            int size = at.isEmpty() ? 1 : ((TreeMap<Integer, Integer>) at).lastKey() + 1;
            int xrefAt = out.size();
            StringBuilder x = new StringBuilder("xref\n0 ").append(size).append("\n0000000000 65535 f \n");
            for (int n = 1; n < size; n++) {
                Integer o = at.get(n);
                x.append(o == null ? "0000000000 65535 f \n" : String.format(Locale.US, "%010d 00000 n \n", o));
            }
            String trail = s.substring(trailer, s.indexOf("startxref", trailer));
            x.append(trail).append("startxref\n").append(xrefAt).append("\n%%EOF\n");
            byte[] tailBytes = x.toString().getBytes(StandardCharsets.ISO_8859_1);
            out.write(tailBytes, 0, tailBytes.length);
            return out.toByteArray();
        } catch (RuntimeException | DataFormatException e) {
            return pdf;
        }
    }

    /** End of the object at {@code start}, after its "endobj" line; a stream is skipped by its length. */
    private static int endOf(String s, int start) {
        int endobj = s.indexOf("endobj", start);
        if (endobj < 0) return -1;
        // Looked for only inside this object: an object without a stream must not scan ahead to
        // the next stream in the file.
        int stream = indexOf(s, "stream\n", start, endobj);
        if (stream >= 0) {
            Matcher l = LENGTH.matcher(s.substring(start, stream));
            if (!l.find()) return -1;
            endobj = s.indexOf("endobj", stream + 7 + Integer.parseInt(l.group(1)));
            if (endobj < 0) return -1;
        }
        int end = endobj + "endobj".length();
        if (end < s.length() && s.charAt(end) == '\r') end++;
        if (end < s.length() && s.charAt(end) == '\n') end++;
        return end;
    }

    /** First {@code t} in {@code s} starting in [from, to), or -1. */
    private static int indexOf(String s, String t, int from, int to) {
        for (int i = from; i < to && i + t.length() <= s.length(); i++)
            if (s.startsWith(t, i)) return i;
        return -1;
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

    private static byte[] inflate(byte[] b) throws DataFormatException {
        Inflater inf = new Inflater();
        inf.setInput(b);
        ByteArrayOutputStream out = new ByteArrayOutputStream(b.length * 4);
        byte[] buf = new byte[4096];
        while (!inf.finished()) {
            int n = inf.inflate(buf);
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break;
            out.write(buf, 0, n);
        }
        inf.end();
        return out.toByteArray();
    }

    private static byte[] deflate(byte[] b) {
        Deflater def = new Deflater();
        def.setInput(b);
        def.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream(b.length);
        byte[] buf = new byte[4096];
        while (!def.finished()) out.write(buf, 0, def.deflate(buf));
        def.end();
        return out.toByteArray();
    }
}
