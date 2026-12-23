package io.github.vipersq.casualtykit.core;

import java.util.HashSet;
import java.util.Set;

/**
 * What a card says about one photo: which file it is, not the image itself. Immutable, as the
 * record on the card is. The file is named by its hash, so {@link #sha} is only ever 64 hex digits:
 * a reference received with anything else gives no photo.
 */
public final class Photo {
    /** The only kind and type written so far; a record of another one is kept on the card and not shown. */
    public static final String KIND = "photo", JPEG = "image/jpeg";
    /** Live photos a card may have before adding another is refused. */
    public static final int MAX_PER_CARD = 10;
    /** Longest caption, in characters. */
    public static final int MAX_CAPTION = 80;

    /** When it was taken or picked. */
    public final long time;
    /** SHA-256 of the file, 64 lower-case hex digits. */
    public final String sha;
    /** Bytes; 0 when not known. */
    public final long size;
    /** Pixels; 0 when not known. */
    public final int width, height;
    /** Empty for none. */
    public final String caption;

    public Photo(long time, String sha, long size, int width, int height, String caption) {
        if (!isSha(sha)) throw new IllegalArgumentException("not a SHA-256: " + sha);
        this.time = time; this.sha = sha;
        this.size = Math.max(0, size); this.width = Math.max(0, width); this.height = Math.max(0, height);
        this.caption = caption(caption);
    }

    public Photo withCaption(String caption) { return new Photo(time, sha, size, width, height, caption); }

    public static boolean isSha(String s) {
        if (s == null || s.length() != 64) return false;
        for (int i = 0; i < 64; i++) { char c = s.charAt(i); if ((c < '0' || c > '9') && (c < 'a' || c > 'f')) return false; }
        return true;
    }

    /**
     * Every hash named anywhere in {@code text}: for a card or draft this version cannot read, so
     * that its photos are not taken for unused.
     */
    public static Set<String> shasIn(String text) {
        Set<String> out = new HashSet<>();
        int from = 0;
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : ' ';
            if (c >= '0' && c <= '9' || c >= 'a' && c <= 'f') continue;
            if (i - from == 64) out.add(text.substring(from, i));
            from = i + 1;
        }
        return out;
    }

    /** A caption as it is kept: one line, no control characters, trimmed, at most {@link #MAX_CAPTION} characters. */
    public static String caption(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        int n = 0;
        boolean gap = false;
        for (int i = 0; i < s.length() && n < MAX_CAPTION; ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (Character.isWhitespace(c) || Character.isISOControl(c)) { gap = sb.length() > 0; continue; }
            // Half a character, or none: it cannot be written as XML.
            if (c >= 0xD800 && c <= 0xDFFF || c == 0xFFFE || c == 0xFFFF) continue;
            if (gap) { gap = false; if (++n == MAX_CAPTION) break; sb.append(' '); }
            sb.appendCodePoint(c);
            n++;
        }
        return sb.toString();
    }
}
