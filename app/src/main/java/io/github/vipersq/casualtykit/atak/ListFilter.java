package io.github.vipersq.casualtykit.atak;

import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.atakmap.android.maps.MapView;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Tccc;

/**
 * What the casualty list shows. Only the screen is filtered: the store, the map and what is sent
 * over CoT are unchanged. The choice is kept on the device.
 */
final class ListFilter {
    private ListFilter() {}

    /** Precedence colour groups as on the triage board: all, red A/B, amber C, green D/E. */
    static final int ALL = 0, RED = 1, AMBER = 2, GREEN = 3;

    private static final String KEY_COLOUR = "casualtykit.filter.colour",
            KEY_HIDE_REQUESTED = "casualtykit.filter.hideRequested",
            KEY_HIDE_EVACUATED = "casualtykit.filter.hideEvacuated",
            KEY_HIDE_DECEASED = "casualtykit.filter.hideDeceased";

    private static SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    static int colour() { return prefs().getInt(KEY_COLOUR, ALL); }
    static void setColour(int g) { prefs().edit().putInt(KEY_COLOUR, g).apply(); }
    static boolean hideRequested() { return prefs().getBoolean(KEY_HIDE_REQUESTED, false); }
    static void setHideRequested(boolean on) { prefs().edit().putBoolean(KEY_HIDE_REQUESTED, on).apply(); }
    static boolean hideEvacuated() { return prefs().getBoolean(KEY_HIDE_EVACUATED, false); }
    static void setHideEvacuated(boolean on) { prefs().edit().putBoolean(KEY_HIDE_EVACUATED, on).apply(); }

    /** Deceased and KIA (black card). Hidden only on request: they still need recovery and accounting. */
    static boolean hideDeceased() { return prefs().getBoolean(KEY_HIDE_DECEASED, false); }
    static void setHideDeceased(boolean on) { prefs().edit().putBoolean(KEY_HIDE_DECEASED, on).apply(); }

    static int group(Tccc.Precedence p) {
        switch (p) {
            case URGENT: case URGENT_SURGICAL: return RED;
            case PRIORITY: return AMBER;
            default: return GREEN;
        }
    }

    static boolean shows(Casualty c) { return shows(c, hideDeceased()); }

    /** Whether the other filters let a casualty through; {@code hideDead} decides the deceased switch. */
    static boolean shows(Casualty c, boolean hideDead) {
        int g = colour();
        if (g != ALL && group(c.precedence) != g) return false;
        if (hideRequested() && c.status == Tccc.Status.EVAC_REQUESTED) return false;
        if (hideDead && c.status.isDead()) return false;
        return !(hideEvacuated() && c.status == Tccc.Status.EVACUATED);
    }

    static boolean active() { return colour() != ALL || hideRequested() || hideEvacuated() || hideDeceased(); }
}
