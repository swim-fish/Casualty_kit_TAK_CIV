package io.github.vipersq.casualtykit.atak;

import android.content.SharedPreferences;
import android.content.res.Resources;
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

    static int index() { return index(prefs().getString(KEY, "")); }

    /** Of a value as it is stored. */
    static int index(String v) {
        for (int i = 0; i < MB.length; i++) if (String.valueOf(MB[i]).equals(v)) return i;
        return DEFAULT;
    }

    static void set(int index) { prefs().edit().putString(KEY, String.valueOf(MB[index])).apply(); }

    static long bytes() { return bytes(index()); }
    private static long bytes(int index) { return MB[index] * BYTES_PER_MB; }

    /**
     * What to say when the limit was changed from one choice to another and the photos here take more
     * than the new one allows; null when there is nothing to say. It does not name a size from which
     * photos are kept again: one more has to fit, so they are full a little below the limit.
     */
    static String over(Resources res, int was, int now, long used) {
        if (bytes(now) >= bytes(was) || used <= bytes(now)) return null;
        // In MB, also above 1 GB: "1.7 GB of 1.6 GB, 10 MB over" does not add up.
        return res.getString(R.string.photo_over_message, mb(used), res.getStringArray(R.array.photo_limit_entries)[now], mb(used - bytes(now)));
    }

    private static String mb(long bytes) { return String.format(Locale.US, "%,d MB", (bytes + BYTES_PER_MB - 1) / BYTES_PER_MB); }

    /** A size as the settings list writes it, rounded up. */
    static String text(long bytes) {
        long mb = (bytes + BYTES_PER_MB - 1) / BYTES_PER_MB;
        return mb < 1000 ? mb + " MB" : String.format(Locale.US, "%.1f GB", Math.ceil(mb / 100.0) / 10);
    }
}
