package io.github.vipersq.casualtykit.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The nationality choices offered on the card: Taiwan military and Taiwan civilian first, then the
 * six 9-line line 8 categories. A Taiwan choice is stored as the non-US category plus the country
 * code, so the 9-line, ATAK's own form and earlier plugin versions still read C or D.
 */
public final class Nationalities {
    private Nationalities() {}

    public static final String TAIWAN = "TW";

    public static final class Choice {
        public final Tccc.Nationality category;
        /** Country code, or empty for the plain category. */
        public final String country;
        Choice(Tccc.Nationality category, String country) { this.category = category; this.country = country; }
    }

    /** In the order of the app's nationality_choice_labels. */
    public static final List<Choice> CHOICES;
    static {
        Choice[] c = new Choice[2 + Tccc.Nationality.values().length];
        c[0] = new Choice(Tccc.Nationality.NONUS_MILITARY, TAIWAN);
        c[1] = new Choice(Tccc.Nationality.NONUS_CIVILIAN, TAIWAN);
        for (Tccc.Nationality n : Tccc.Nationality.values()) c[2 + n.ordinal()] = new Choice(n, "");
        CHOICES = Collections.unmodifiableList(Arrays.asList(c));
    }

    /** The choice that matches the card; a country we do not offer shows as its plain category. */
    public static int indexOf(Casualty c) {
        for (int i = 0; i < CHOICES.size(); i++) {
            Choice ch = CHOICES.get(i);
            if (ch.category == c.nationality && ch.country.equals(c.country)) return i;
        }
        return plain(c.nationality);
    }

    /** Index of a plain category in {@link #CHOICES}. */
    public static int plain(Tccc.Nationality n) { return 2 + n.ordinal(); }

    /** Stable text for a choice, kept in settings: the category name, plus ":" and the country if any. */
    public static String key(int index) {
        Choice ch = CHOICES.get(index);
        return ch.country.isEmpty() ? ch.category.name() : ch.category.name() + ":" + ch.country;
    }

    /** The choice a stored key names; an empty or unknown key gives US MILITARY, the original default. */
    public static int indexOfKey(String key) {
        for (int i = 0; i < CHOICES.size(); i++) if (key(i).equals(key)) return i;
        return plain(Tccc.Nationality.US_MILITARY);
    }

    /** The choice shown for a card that gives no nationality; set by the app from its settings. */
    private static volatile int missing = plain(Tccc.Nationality.US_MILITARY);

    /** Use this choice for cards that give no nationality, e.g. the device's default nationality. */
    public static void setMissing(int index) {
        if (index >= 0 && index < CHOICES.size()) missing = index;
    }

    /** Give a card that carries no nationality the one set by {@link #setMissing}. */
    public static void applyMissing(Casualty c) { apply(c, missing); }

    public static void apply(Casualty c, int index) {
        Choice ch = CHOICES.get(index);
        c.nationality = ch.category;
        c.country = ch.country;
    }

    /**
     * A received country code, kept only when it is two or three letters and the category is a
     * non-US one; anything else is dropped.
     */
    public static String country(Tccc.Nationality category, String raw) {
        if (category != Tccc.Nationality.NONUS_MILITARY && category != Tccc.Nationality.NONUS_CIVILIAN) return "";
        String s = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        return s.matches("[A-Z]{2,3}") ? s : "";
    }
}
