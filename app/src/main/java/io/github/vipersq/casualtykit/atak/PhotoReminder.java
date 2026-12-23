package io.github.vipersq.casualtykit.atak;

import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.atakmap.android.maps.MapView;

/**
 * The reminder to keep faces and names out of photos: shown once, before the first photo on this
 * device, unless turned off. Kept on the device; not in shared settings files.
 */
final class PhotoReminder {
    private PhotoReminder() {}

    /** Same key as the choice under ATAK Settings (casualtykit_preferences.xml). */
    static final String KEY = "casualtykit.photo_reminder";
    /** Values in the order of the settings list; the first is the default. */
    private static final String[] VALUES = { "first", "off" };
    private static final String KEY_SEEN = "casualtykit_device.photo_reminder_seen";

    private static SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    private static boolean off() { return VALUES[1].equals(prefs().getString(KEY, VALUES[0])); }

    static boolean due() { return !off() && !prefs().getBoolean(KEY_SEEN, false); }
    static void seen() { prefs().edit().putBoolean(KEY_SEEN, true).apply(); }

    static int index() { return off() ? 1 : 0; }

    static void set(int index) { prefs().edit().putString(KEY, VALUES[index]).apply(); }

    /** The setting was changed, here or under ATAK Settings: turned on again, it is shown again. */
    static void changed() { prefs().edit().remove(KEY_SEEN).apply(); }
}
