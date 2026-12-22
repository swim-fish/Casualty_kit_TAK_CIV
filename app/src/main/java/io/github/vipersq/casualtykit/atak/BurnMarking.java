package io.github.vipersq.casualtykit.atak;

import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.atakmap.android.maps.MapView;

/**
 * What a tap in the Burns view does when the pane opens: marks the region with the depth brush, or
 * opens the burn menu for it. The buttons above the figures switch between the two at any time.
 * Kept on the device; not in shared settings files.
 */
final class BurnMarking {
    private BurnMarking() {}

    /** Same key as the choice under ATAK Settings (casualtykit_preferences.xml). */
    static final String KEY = "casualtykit.burn_marking";
    /** Values in the order of the settings list; the first is the default. */
    private static final String[] VALUES = { "tap", "menu" };

    private static SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    static boolean menu() { return VALUES[1].equals(prefs().getString(KEY, VALUES[0])); }

    static int index() { return menu() ? 1 : 0; }

    static void set(int index) { prefs().edit().putString(KEY, VALUES[index]).apply(); }
}
