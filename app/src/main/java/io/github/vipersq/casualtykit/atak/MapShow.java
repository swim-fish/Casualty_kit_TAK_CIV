package io.github.vipersq.casualtykit.atak;

import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.atakmap.android.maps.MapView;

/**
 * Which casualty markers this device shows on its map. Only this device's display changes: the
 * markers stay, their cards are still merged and sent, and other devices show what they choose.
 * The choice is kept on the device.
 */
final class MapShow {
    private MapShow() {}

    /** Every card that is not withdrawn. */
    static final int ALL = 0;
    /** The cards the list shows: its filter, and while the list is open its search and board pick. */
    static final int LIST = 1;
    /** Only the card open on screen; with none open, as {@link #LIST}. */
    static final int OPEN = 2;

    private static final String KEY = "casualtykit.map.show";

    private static SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    /** Clamped, so a stored value from another version always means one of the three. */
    static int mode() {
        int m = prefs().getInt(KEY, ALL);
        return m < ALL || m > OPEN ? ALL : m;
    }

    static void setMode(int m) { prefs().edit().putInt(KEY, m).apply(); }
}
