package io.github.vipersq.casualtykit.core;

/** Zhuyin (bopomofo) symbols a keyboard puts in a field while a character is being composed. */
public final class Zhuyin {
    private Zhuyin() {}

    /**
     * {@code text} without the Zhuyin symbols and tone marks from {@code from} to {@code to}, the
     * part the keyboard is still composing; a negative {@code from} means nothing is composed.
     * Other text in that part stays: English keyboards compose the whole word being typed.
     */
    public static String withoutComposing(CharSequence text, int from, int to) {
        int a = Math.min(from, to), b = Math.min(Math.max(from, to), text.length());
        if (a < 0 || a >= b) return text.toString();
        StringBuilder sb = new StringBuilder(text.length()).append(text, 0, a);
        for (int i = a; i < b; i++) if (!isSymbol(text.charAt(i))) sb.append(text.charAt(i));
        return sb.append(text, b, text.length()).toString();
    }

    private static boolean isSymbol(char c) {
        return c >= 0x3105 && c <= 0x312F || c >= 0x31A0 && c <= 0x31BF
                || c == 0x02C7 || c == 0x02CA || c == 0x02CB || c == 0x02D9 || c == 0x02C9;
    }
}
