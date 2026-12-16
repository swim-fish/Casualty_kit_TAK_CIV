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
            KEY_HIDE_DECEASED = "casualtykit.filter.hideDeceased",
            KEY_ALL_INCIDENTS = "casualtykit.filter.allIncidents",
            KEY_HIDE_MINE_HANDED = "casualtykit.filter.hideMineHanded",
            KEY_HIDE_HANDED = "casualtykit.filter.hideHanded";
    /** Same key as the ATAK settings page (casualtykit_preferences.xml). */
    static final String KEY_INCIDENT = "casualtykit.incident";

    private static SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    /** Clamped, so a stored value from another version can never index past the colour list. */
    static int colour() {
        int g = prefs().getInt(KEY_COLOUR, ALL);
        return g < ALL || g > GREEN ? ALL : g;
    }
    static void setColour(int g) { prefs().edit().putInt(KEY_COLOUR, g).apply(); }
    static boolean hideRequested() { return prefs().getBoolean(KEY_HIDE_REQUESTED, false); }
    static void setHideRequested(boolean on) { prefs().edit().putBoolean(KEY_HIDE_REQUESTED, on).apply(); }
    static boolean hideEvacuated() { return prefs().getBoolean(KEY_HIDE_EVACUATED, false); }
    static void setHideEvacuated(boolean on) { prefs().edit().putBoolean(KEY_HIDE_EVACUATED, on).apply(); }

    /** Deceased and KIA (black card). Hidden only on request: they still need recovery and accounting. */
    static boolean hideDeceased() { return prefs().getBoolean(KEY_HIDE_DECEASED, false); }
    static void setHideDeceased(boolean on) { prefs().edit().putBoolean(KEY_HIDE_DECEASED, on).apply(); }

    /** Casualties this device handed over last: another team has them now. */
    static boolean hideMineHanded() { return prefs().getBoolean(KEY_HIDE_MINE_HANDED, false); }
    static void setHideMineHanded(boolean on) { prefs().edit().putBoolean(KEY_HIDE_MINE_HANDED, on).apply(); }

    /** Every casualty handed over, by anyone. */
    static boolean hideHanded() { return prefs().getBoolean(KEY_HIDE_HANDED, false); }
    static void setHideHanded(boolean on) { prefs().edit().putBoolean(KEY_HIDE_HANDED, on).apply(); }

    /** This device's current incident; new cards take it. Empty when none is set. */
    static String incident() {
        String s = prefs().getString(KEY_INCIDENT, "");
        return s == null ? "" : s.trim();
    }
    static void setIncident(String s) { prefs().edit().putString(KEY_INCIDENT, s == null ? "" : s.trim()).apply(); }
    /** The list shows every incident instead of the current one. */
    static boolean allIncidents() { return prefs().getBoolean(KEY_ALL_INCIDENTS, false); }
    static void setAllIncidents(boolean on) { prefs().edit().putBoolean(KEY_ALL_INCIDENTS, on).apply(); }

    /**
     * True when the card belongs to another incident and the list is limited to the current one.
     * Cards without an incident are never hidden this way, so nothing disappears by accident.
     */
    static boolean otherIncident(Casualty c) {
        String cur = incident();
        return !cur.isEmpty() && !c.incident.isEmpty() && !c.incident.equals(cur);
    }

    static int group(Tccc.Precedence p) {
        switch (p) {
            case URGENT: case URGENT_SURGICAL: return RED;
            case PRIORITY: return AMBER;
            default: return GREEN;
        }
    }

    /**
     * {@code handed}: the casualty was handed over; {@code handedByMe}: the latest handover on the
     * card was made on this device.
     */
    static boolean shows(Casualty c, boolean handed, boolean handedByMe) { return shows(c, handed, handedByMe, hideDeceased(), true); }

    /**
     * Whether the other filters let a casualty through; {@code hideDead} decides the deceased
     * switch, and {@code handOff} whether the two handover switches count.
     */
    static boolean shows(Casualty c, boolean handed, boolean handedByMe, boolean hideDead, boolean handOff) {
        if (handOff && (hideHanded() && handed || hideMineHanded() && handedByMe)) return false;
        if (!allIncidents() && otherIncident(c)) return false;
        int g = colour();
        if (g != ALL && group(c.precedence) != g) return false;
        if (hideRequested() && c.status == Tccc.Status.EVAC_REQUESTED) return false;
        if (hideDead && c.status.isDead()) return false;
        return !(hideEvacuated() && c.status == Tccc.Status.EVACUATED);
    }

    /**
     * The filter as it is now, read once: a list of thousands of cards asks for each card, and
     * reading the settings every time cost more than the rest of the list.
     */
    static final class Snapshot {
        final boolean hideHanded = hideHanded(), hideMineHanded = hideMineHanded(), allIncidents = allIncidents(),
                hideRequested = hideRequested(), hideDeceased = hideDeceased(), hideEvacuated = hideEvacuated();
        final int colour = colour();
        final String incident = incident();

        boolean shows(Casualty c, boolean handed, boolean handedByMe) { return shows(c, handed, handedByMe, hideDeceased, true); }

        /** As {@link ListFilter#shows(Casualty, boolean, boolean, boolean, boolean)}. */
        boolean shows(Casualty c, boolean handed, boolean handedByMe, boolean hideDead, boolean handOff) {
            if (handOff && (hideHanded && handed || hideMineHanded && handedByMe)) return false;
            if (!allIncidents && !incident.isEmpty() && !c.incident.isEmpty() && !c.incident.equals(incident)) return false;
            if (colour != ALL && group(c.precedence) != colour) return false;
            if (hideRequested && c.status == Tccc.Status.EVAC_REQUESTED) return false;
            if (hideDead && c.status.isDead()) return false;
            return !(hideEvacuated && c.status == Tccc.Status.EVACUATED);
        }
    }

    static boolean active() { return colour() != ALL || hideRequested() || hideEvacuated() || hideDeceased() || hideMineHanded() || hideHanded(); }
}
