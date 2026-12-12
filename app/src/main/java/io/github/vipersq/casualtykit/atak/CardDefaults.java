package io.github.vipersq.casualtykit.atak;

import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.atakmap.android.maps.MapView;

import io.github.vipersq.casualtykit.core.Nationalities;

/** Values a new casualty card starts with. Kept on the device. */
final class CardDefaults {
    private CardDefaults() {}

    /** Same key as the ATAK settings page (casualtykit_preferences.xml); the value is a {@link Nationalities#key}. */
    static final String KEY_NATIONALITY = "casualtykit.nationality";

    private static SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    /**
     * Index into {@link Nationalities#CHOICES}. Until the user picks one, the default comes from the
     * UI language (string nationality_default_key): Taiwan civilian in Chinese, US MILITARY otherwise.
     */
    static int nationality(String languageDefault) {
        String k = prefs().getString(KEY_NATIONALITY, "");
        return Nationalities.indexOfKey(k == null || k.isEmpty() ? languageDefault : k);
    }
    static void setNationality(int index) { prefs().edit().putString(KEY_NATIONALITY, Nationalities.key(index)).apply(); }
}
