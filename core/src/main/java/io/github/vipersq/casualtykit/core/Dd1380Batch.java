package io.github.vipersq.casualtykit.core;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * A DD Form 1380 batch export, before anything is drawn: which cards go into which part, how many
 * pages each has, the page each card starts on, file and entry names, and index.csv. Plain Java, so
 * the plan is tested on a desktop JVM. See docs/plans/dd1380-batch-export.md (R1–R4, step B1).
 */
public final class Dd1380Batch {
    private Dd1380Batch() {}

    /** At most this many cards in one file (R4.1). */
    public static final int MAX_CARDS = 500;
    /** Index rows per page (R3.2), as many as the index layout holds. */
    public static final int INDEX_ROWS = Dd1380IndexSheet.ROWS;

    /** Pass 1: the pages one card takes (front, back and continuation pages), from a metrics-only layout. */
    public interface Pages { int of(Casualty c); }

    /** Whether a card was written by a newer plugin version (R1.4). */
    public interface Newer { boolean of(Casualty c); }

    /** Part size: cards, and optionally bytes (Send as a Mission Package, R4.3). */
    public static final class Limits {
        public int maxCards = MAX_CARDS;
        /** Bytes a part may take, already with any margin applied; 0 for no byte limit. */
        public long budget;
        /** Bytes of a file before its first page (the form backgrounds, about 528 KB in a PDF). */
        public long fixedBytes;
        /** Bytes per page of the chosen format (B0: about 1.6 KB in a PDF, 350 KB PNG, 290 KB JPEG). */
        public long bytesPerPage;
    }

    /** One file of a batch. Cards {@code from} to {@code to} (exclusive) of the plan, in order. */
    public static final class Part {
        /** 1-based; {@link #of} parts in the batch. */
        public final int number, of;
        public final int from, to;
        /** Index pages at the start of this part. */
        public final int indexPages;
        /** Every page of the part: its index and its cards. */
        public final int pages;
        /** Estimated bytes; 0 when no bytes per page were given. */
        public final long bytes;

        Part(int number, int of, int from, int to, int indexPages, int pages, long bytes) {
            this.number = number; this.of = of; this.from = from; this.to = to;
            this.indexPages = indexPages; this.pages = pages; this.bytes = bytes;
        }

        public int cards() { return to - from; }
    }

    /** Pass 1 of a batch: a snapshot of the cards and everything about them but the drawing. */
    public static final class Plan {
        /** The cards in export order, as they were when the batch was confirmed (R1.2). */
        public final List<Casualty> cards;
        public final List<Part> parts;
        /** When the snapshot was taken, ms since 1970 (UTC in names). */
        public final long snapshot;
        private final int[] pages, first;
        private final boolean[] newer;
        private final int[] partOf;
        private final long budget;

        Plan(List<Casualty> cards, int[] pages, boolean[] newer, List<Part> parts, long snapshot, long budget) {
            this.cards = Collections.unmodifiableList(cards);
            this.pages = pages;
            this.newer = newer;
            this.parts = Collections.unmodifiableList(parts);
            this.snapshot = snapshot;
            this.budget = budget;
            first = new int[cards.size()];
            partOf = new int[cards.size()];
            for (int p = 0; p < parts.size(); p++) {
                Part part = parts.get(p);
                int at = part.indexPages + 1;
                for (int i = part.from; i < part.to; i++) { first[i] = at; at += pages[i]; partOf[i] = p; }
            }
        }

        public int size() { return cards.size(); }

        /** Pages of card {@code i} (0-based). */
        public int pages(int i) { return pages[i]; }

        /** The page card {@code i} starts on in its part's PDF, 1-based, after the index pages. */
        public int firstPage(int i) { return first[i]; }

        public Part partOf(int i) { return parts.get(partOf[i]); }

        /** The card's number in the index, 1-based over the whole batch. */
        public int number(int i) { return i + 1; }

        /** Digits of the largest number, for zero-padded entry names. */
        public int width() { return Math.max(1, String.valueOf(cards.size()).length()); }

        public boolean newer(int i) { return newer[i]; }

        /** False when a part is over the byte budget: a single card larger than the budget gets a part of its own. */
        public boolean fits() {
            if (budget <= 0) return true;
            for (Part p : parts) if (p.bytes > budget) return false;
            return true;
        }
    }

    /** Index pages for {@code cards} rows, at least one. */
    public static int indexPages(int cards) { return Math.max(1, (cards + INDEX_ROWS - 1) / INDEX_ROWS); }

    /**
     * Pass 1 (R3.3): the page count of every card, then the parts. With no byte limit the cards are
     * split into the fewest parts of at most {@code maxCards}, of equal size (sizes differ by at most
     * one). With a byte limit the parts are equal when equal parts fit, otherwise filled in order.
     */
    public static Plan plan(List<Casualty> cards, Pages pages, Newer newer, Limits l, long snapshot) {
        List<Casualty> snap = new ArrayList<>(cards);
        int n = snap.size();
        int[] p = new int[n];
        boolean[] nw = new boolean[n];
        for (int i = 0; i < n; i++) {
            Casualty c = snap.get(i);
            p[i] = Math.max(2, pages.of(c));
            nw[i] = newer != null && newer.of(c);
        }
        int max = Math.max(1, l.maxCards);
        List<int[]> ranges;
        if (n == 0) ranges = new ArrayList<>();
        else if (l.budget <= 0 || l.bytesPerPage <= 0) ranges = equal(n, (n + max - 1) / max);
        else {
            List<int[]> filled = filled(p, max, l);
            List<int[]> even = equal(n, filled.size());
            ranges = within(even, p, l) ? even : filled;
        }
        List<Part> parts = new ArrayList<>();
        for (int k = 0; k < ranges.size(); k++) {
            int a = ranges.get(k)[0], b = ranges.get(k)[1];
            int idx = indexPages(b - a), all = idx + sum(p, a, b);
            parts.add(new Part(k + 1, ranges.size(), a, b, idx, all, bytes(l, all)));
        }
        return new Plan(snap, p, nw, parts, snapshot, l.budget);
    }

    private static List<int[]> equal(int n, int k) {
        List<int[]> out = new ArrayList<>();
        int base = n / k, extra = n % k, at = 0;
        for (int i = 0; i < k; i++) {
            int size = base + (i < extra ? 1 : 0);
            out.add(new int[] { at, at + size });
            at += size;
        }
        return out;
    }

    private static List<int[]> filled(int[] p, int max, Limits l) {
        List<int[]> out = new ArrayList<>();
        int from = 0;
        while (from < p.length) {
            int to = from + 1;
            while (to < p.length && to - from < max && bytes(l, indexPages(to + 1 - from) + sum(p, from, to + 1)) <= l.budget) to++;
            out.add(new int[] { from, to });
            from = to;
        }
        return out;
    }

    private static boolean within(List<int[]> ranges, int[] p, Limits l) {
        for (int[] r : ranges) if (bytes(l, indexPages(r[1] - r[0]) + sum(p, r[0], r[1])) > l.budget) return false;
        return true;
    }

    private static int sum(int[] p, int a, int b) { int s = 0; for (int i = a; i < b; i++) s += p[i]; return s; }

    private static long bytes(Limits l, int pages) { return l.bytesPerPage <= 0 ? 0 : l.fixedBytes + (long) pages * l.bytesPerPage; }

    // ------------------------------------------------------------------ one card's form (R9)

    /**
     * The options for one card of a batch, from the batch's {@code base}: no typed Last 4 (each card
     * takes it from its Battle Roster #, R9.1), and the device's "My last 4" as the first
     * responder's only when the card's First Responder is this device's callsign (R9.2).
     */
    public static Dd1380.Options options(Dd1380.Options base, Casualty c, String callsign, String myLast4, boolean newer) {
        Dd1380.Options o = new Dd1380.Options();
        o.zone = base.zone; o.version = base.version; o.now = base.now; o.lang = base.lang;
        o.notesLines = base.notesLines; o.notesWidth = base.notesWidth; o.measure = base.measure;
        o.last4 = "";
        String me = callsign == null ? "" : callsign.trim();
        o.responderLast4 = !me.isEmpty() && me.equalsIgnoreCase(c.firstResponder.trim()) && myLast4 != null ? myLast4 : "";
        o.newer = newer;
        return o;
    }

    // ------------------------------------------------------------------ names (R2.2, R2.4)

    /** DD1380-BATCH-&lt;count&gt;-&lt;yyyyMMdd-HHmmss&gt;Z: no name or Battle Roster # (R2.4, R10.2). */
    public static String baseName(Plan p) { return "DD1380-BATCH-" + p.size() + "-" + stamp(p.snapshot) + "Z"; }

    /**
     * {@code ""}, or "-2", "-3"... when a file of another batch already uses the base name: any file
     * named base + "." or base + "-part", finished or {@code .partial}.
     */
    public static String freeSuffix(Collection<String> files, Plan p) {
        String base = baseName(p);
        String suffix = "";
        for (int n = 2; taken(files, base + suffix); n++) suffix = "-" + n;
        return suffix;
    }

    private static boolean taken(Collection<String> files, String base) {
        for (String f : files) if (f.startsWith(base + ".") || f.startsWith(base + "-part")) return true;
        return false;
    }

    /** The file of one part: base, suffix, "-part1of3" when there are parts, then "." and {@code ext}. */
    public static String fileName(Plan p, String suffix, Part part, String ext) {
        return baseName(p) + suffix + (part.of > 1 ? "-part" + part.number + "of" + part.of : "") + "." + ext;
    }

    /** A ZIP entry: NNNN-DD1380-CAS-&lt;last 4 of uid&gt;-front.png, -back, -cont1... (R2.2). */
    public static String entryName(Plan p, int i, int page, String ext) {
        String side = page == 0 ? "front" : page == 1 ? "back" : "cont" + (page - 1);
        return pad(p.number(i), p.width()) + "-DD1380-CAS-" + uidTail(p.cards.get(i).uid) + "-" + side + "." + ext;
    }

    /** The last 4 letters or digits of a uid, upper case, as single-card file names use them. */
    public static String uidTail(String uid) {
        String u = uid == null ? "" : uid.replaceAll("[^A-Za-z0-9]", "");
        return (u.length() >= 4 ? u.substring(u.length() - 4) : u).toUpperCase(Locale.US);
    }

    private static String pad(int v, int width) {
        StringBuilder s = new StringBuilder(String.valueOf(v));
        while (s.length() < width) s.insert(0, '0');
        return s.toString();
    }

    private static String stamp(long t) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(t));
    }

    // ------------------------------------------------------------------ index.csv (R2.3)

    /**
     * index.csv of one part: UTF-8 text with a BOM (the caller writes it as UTF-8), CRLF, headings in
     * the form language. {@code imageExt} is null for a PDF (a "pages" column such as "14-16") or
     * the image extension for a ZIP (a "files" column naming the entries, separated by spaces).
     */
    public static String csv(Plan p, Part part, Dd1380.Options o, String imageExt) {
        Dd1380Text w = Dd1380Text.of(o.lang);
        String[] h = w.csvHeadings();
        StringBuilder sb = new StringBuilder("\uFEFF");
        row(sb, h[0], h[1], h[2], h[3], h[4], h[5], h[6], h[7], h[8], h[9], imageExt == null ? h[10] : h[11], h[12]);
        for (int i = part.from; i < part.to; i++) {
            Casualty c = p.cards.get(i);
            String where;
            if (imageExt == null) {
                int a = p.firstPage(i), b = a + p.pages(i) - 1;
                where = a + "-" + b;
            } else {
                StringBuilder f = new StringBuilder();
                for (int k = 0; k < p.pages(i); k++) f.append(k == 0 ? "" : " ").append(entryName(p, i, k, imageExt));
                where = f.toString();
            }
            row(sb, String.valueOf(p.number(i)), c.label(), c.name.trim(), c.unit.trim(), c.incident.trim(),
                    w.evac(Dd1380.evac(c.precedence)), w.listStatus(c.status), Dd1380.injuryTime(c, o),
                    c.rosterId.trim(), c.uid, where, p.newer(i) ? w.newerMark() : "");
        }
        return sb.toString();
    }

    private static void row(StringBuilder sb, String... cells) {
        for (int i = 0; i < cells.length; i++) sb.append(i == 0 ? "" : ",").append(cell(cells[i]));
        sb.append("\r\n");
    }

    /**
     * A CSV cell: quoted when it holds a comma, quote or line break. A cell a spreadsheet would read
     * as a formula (=, +, -, @ first) gets a leading apostrophe, as typed text cannot be trusted.
     */
    static String cell(String s) {
        String v = s == null ? "" : s;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) v = "'" + v;
        if (v.indexOf(',') >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0)
            v = "\"" + v.replace("\"", "\"\"") + "\"";
        return v;
    }
}
