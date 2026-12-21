package io.github.vipersq.casualtykit.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Adds one button to an ATAK radial menu given as XML text (such as ATAK's own
 * {@code menus/b-m-p-s-m.xml}), without an XML parser: the text is edited, not parsed and
 * written again, so nothing in it is resolved or expanded, and everything ATAK fills in later
 * (such as {@code ${uid}} or {@code !{${removable}}}) stays as it was.
 *
 * Only a plain menu is accepted: a {@code <menu>} root, no DOCTYPE or entity declarations, no
 * CDATA. Comments are dropped. Anything else gives null and the caller keeps ATAK's menu.
 */
public final class RadialMenuXml {
    private RadialMenuXml() {}

    /** Larger than any ATAK menu file; a longer text is refused. */
    public static final int MAX_LENGTH = 64 * 1024;
    /** The span ATAK gives each button when the menu does not say. */
    static final float DEFAULT_SPAN = 40f;

    private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern PROLOG = Pattern.compile("\\A\\s*(<\\?xml[^>]*\\?>)?\\s*");
    private static final Pattern BUTTON = Pattern.compile("<button[\\s/>]");
    private static final Pattern SPAN = Pattern.compile("(\\sbuttonSpan\\s*=\\s*)(['\"])([^'\"]*)\\2");

    /**
     * The menu with a last button that has the given icon and onClick values, or null if the text
     * is not a plain menu. When the buttons would no longer fit the ring at their span, the span is
     * made 360 divided by the number of buttons.
     */
    public static String withButton(String menu, String icon, String onClick) {
        if (menu == null || menu.length() > MAX_LENGTH || icon == null || icon.isEmpty()
                || onClick == null || onClick.isEmpty()) return null;
        if (menu.contains("<!DOCTYPE") || menu.contains("<!ENTITY") || menu.contains("<![CDATA[")) return null;
        String text = COMMENT.matcher(menu).replaceAll("");
        if (text.contains("<!--")) return null;

        Matcher prolog = PROLOG.matcher(text);
        int root = prolog.find() ? prolog.end() : 0;
        if (!text.startsWith("<menu", root) || text.length() <= root + 5
                || !isTagEnd(text.charAt(root + 5))) return null;
        int rootEnd = endOfTag(text, root);
        if (rootEnd < 0 || text.charAt(rootEnd - 1) == '/') return null;
        int close = text.lastIndexOf("</menu>");
        if (close < rootEnd || !text.substring(close + "</menu>".length()).trim().isEmpty()) return null;

        int buttons = 1;
        Matcher b = BUTTON.matcher(text);
        while (b.find()) buttons++;

        String start = text.substring(root, rootEnd + 1);
        Matcher span = SPAN.matcher(start);
        float each = DEFAULT_SPAN;
        boolean hasSpan = span.find();
        if (hasSpan) {
            try { each = Float.parseFloat(span.group(3).trim()); } catch (NumberFormatException e) { return null; }
        }
        if (buttons * each > 360f) {
            String fit = String.valueOf(360f / buttons);
            start = hasSpan
                    ? start.substring(0, span.start()) + span.group(1) + span.group(2) + fit + span.group(2)
                            + start.substring(span.end())
                    : start.substring(0, 5) + " buttonSpan='" + fit + "'" + start.substring(5);
        }

        String button = "    <button icon='" + attr(icon) + "'\n            onClick='" + attr(onClick) + "' />\n\n";
        return text.substring(0, root) + start + text.substring(rootEnd + 1, close) + button + text.substring(close);
    }

    private static boolean isTagEnd(char c) { return Character.isWhitespace(c) || c == '>' || c == '/'; }

    /** Index of the '>' closing the tag that starts at {@code from}, skipping quoted values; -1 if none. */
    private static int endOfTag(String s, int from) {
        char quote = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) { if (c == quote) quote = 0; }
            else if (c == '\'' || c == '"') quote = c;
            else if (c == '>') return i;
            else if (c == '<' && i > from) return -1;
        }
        return -1;
    }

    private static String attr(String v) {
        return v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("'", "&apos;").replace("\"", "&quot;");
    }
}
