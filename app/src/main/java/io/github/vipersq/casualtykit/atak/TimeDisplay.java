package io.github.vipersq.casualtykit.atak;

import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.atakmap.android.maps.MapView;

/**
 * How times are shown on the plugin's screens: in the device's local time, or as a Zulu date-time
 * group. Only the screens follow this; MIST, 9-line and CoT always carry Zulu time, so every
 * device reads the same report.
 */
final class TimeDisplay {
    private TimeDisplay() {}

    /** Same key as the time choice under ATAK Settings (casualtykit_preferences.xml). */
    private static final String KEY = "casualtykit.time";
    /** Values in the order of the settings list; the first is the default. */
    static final String[] VALUES = { "local", "zulu" };

    private static SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    static int index() {
        String v = prefs().getString(KEY, VALUES[0]);
        for (int i = 0; i < VALUES.length; i++) if (VALUES[i].equals(v)) return i;
        return 0;
    }

    static boolean zulu() { return index() == 1; }

    static void set(int index) { prefs().edit().putString(KEY, VALUES[index]).apply(); }
}
