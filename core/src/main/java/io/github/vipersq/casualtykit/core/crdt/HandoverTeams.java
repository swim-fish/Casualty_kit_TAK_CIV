package io.github.vipersq.casualtykit.core.crdt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The teams offered when handing a casualty over: a list kept in the settings, and the teams
 * casualties on this device were handed over to before. Names are compared without case or
 * surrounding spaces, so "MEDEVAC-1" and " medevac-1" are offered once.
 */
public final class HandoverTeams {
    private HandoverTeams() {}

    /**
     * The teams in a settings text, one per line or separated by commas (a one-line field under
     * ATAK Settings), in order, without blanks or repeats.
     */
    public static List<String> parse(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        Set<String> seen = new HashSet<>();
        for (String line : text.split("\\r?\\n|[,，]")) {
            String t = line.trim();
            if (!t.isEmpty() && seen.add(key(t))) out.add(t);
        }
        return out;
    }

    /** The teams as one per line, for storing in the settings. */
    public static String join(List<String> teams) {
        StringBuilder b = new StringBuilder();
        for (String t : parse(String.join("\n", teams))) b.append(b.length() == 0 ? "" : "\n").append(t);
        return b.toString();
    }

    /**
     * The teams the cards were handed over to, the most recent handover first, at most {@code max},
     * leaving out those in {@code except} (the settings list, already offered). Withdrawn cards and
     * voided handovers are left out.
     */
    public static List<String> recent(Iterable<Card> cards, int max, List<String> except) {
        return recent(cards, "to", max, except);
    }

    /** As {@link #recent(Iterable, int, List)}, for an attribute of the handover: "to" (team) or "at" (place). */
    public static List<String> recent(Iterable<Card> cards, String attr, int max, List<String> except) {
        List<Entry> all = new ArrayList<>();
        for (Card c : cards) if (c != null && !c.isVoided()) all.addAll(c.live(Entry.HANDOVER));
        Collections.sort(all, (a, b) -> Long.compare(b.time, a.time));
        Set<String> seen = new HashSet<>();
        if (except != null) for (String t : except) seen.add(key(t));
        List<String> out = new ArrayList<>();
        for (Entry e : all) {
            String t = e.get(attr).trim();
            if (out.size() >= max) break;
            if (!t.isEmpty() && seen.add(key(t))) out.add(t);
        }
        return out;
    }

    /** True if {@code a} and {@code b} name the same team. */
    public static boolean same(String a, String b) { return key(a).equals(key(b)); }

    private static String key(String t) { return t == null ? "" : t.trim().toLowerCase(Locale.ROOT); }
}
