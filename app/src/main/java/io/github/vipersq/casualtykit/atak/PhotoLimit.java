package io.github.vipersq.casualtykit.atak;

import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.atakmap.android.maps.MapView;

import java.util.Locale;

/**
 * How much space the photos may take on this device. Kept on the device, not in shared settings
 * files: devices differ in how much room they have.
 */
final class PhotoLimit {
    private PhotoLimit() {}

    /** Same key and values as the choice under ATAK Settings (casualtykit_preferences.xml). */
    static final String KEY = "casualtykit.photo_limit";
    /** In MB, in the order of the settings list. */
    private static final int[] MB = { 400, 800, 1600, 3200 };
    private static final int DEFAULT = 1;
    /** As Android counts storage. */
    private static final long BYTES_PER_MB = 1_000_000;

    private static SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    static int index() {
        String v = prefs().getString(KEY, "");
        for (int i = 0; i < MB.length; i++) if (String.valueOf(MB[i]).equals(v)) return i;
        return DEFAULT;
    }

    static void set(int index) { prefs().edit().putString(KEY, String.valueOf(MB[index])).apply(); }

    static long bytes() { return MB[index()] * BYTES_PER_MB; }

    /** A size as the settings list writes it, rounded up. */
    static String text(long bytes) {
        long mb = (bytes + BYTES_PER_MB - 1) / BYTES_PER_MB;
        return mb < 1000 ? mb + " MB" : String.format(Locale.US, "%.1f GB", Math.ceil(mb / 100.0) / 10);
    }
}
