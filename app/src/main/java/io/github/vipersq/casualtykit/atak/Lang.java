package io.github.vipersq.casualtykit.atak;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.preference.PreferenceManager;

import com.atakmap.android.maps.MapView;

import java.util.Locale;

/**
 * Language of the plugin's own screens. The choice only selects which resources the UI reads:
 * it never changes the process locale, because the plugin runs inside ATAK and that would change
 * ATAK too. Data on the card and in CoT stays in English whatever is chosen.
 */
final class Lang {
    private Lang() {}

    private static final String KEY = "casualtykit.language";
    /** Language tags in the order of the settings list; empty means follow ATAK. */
    static final String[] TAGS = { "", "en", "zh-TW" };

    private static SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    static String tag() {
        String t = prefs().getString(KEY, "");
        return t == null ? "" : t;
    }

    static int index() {
        String t = tag();
        for (int i = 0; i < TAGS.length; i++) if (TAGS[i].equals(t)) return i;
        return 0;
    }

    static void set(String tag) { prefs().edit().putString(KEY, tag).apply(); }

    /** Resources in the chosen language, or the plugin's own resources when following ATAK. */
    static Resources resources(Context plugin) {
        String t = tag();
        if (t.isEmpty()) return plugin.getResources();
        Configuration conf = new Configuration(plugin.getResources().getConfiguration());
        conf.setLocale(Locale.forLanguageTag(t));
        return plugin.createConfigurationContext(conf).getResources();
    }
}
