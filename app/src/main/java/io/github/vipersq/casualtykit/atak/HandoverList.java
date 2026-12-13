package io.github.vipersq.casualtykit.atak;

import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.atakmap.android.contact.Contact;
import com.atakmap.android.contact.Contacts;
import com.atakmap.android.contact.IndividualContact;
import com.atakmap.android.maps.MapView;

import java.util.ArrayList;
import java.util.List;

import io.github.vipersq.casualtykit.core.crdt.HandoverTeams;

/**
 * Where the teams offered in the handover dialog come from: a list kept in the settings (same key
 * as under ATAK Settings, so it can also arrive in a preference file), and the ATAK contacts
 * currently reporting. Recently used teams come from the cards, see {@link Repo#recentHandoverTeams}.
 */
final class HandoverList {
    private HandoverList() {}

    /** Same key as the team list under ATAK Settings (casualtykit_preferences.xml). */
    static final String KEY = "casualtykit.handover_teams";

    private static SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    static List<String> teams() { return HandoverTeams.parse(prefs().getString(KEY, "")); }

    static void setTeams(String text) { prefs().edit().putString(KEY, HandoverTeams.join(HandoverTeams.parse(text))).apply(); }

    /** Same key as the place list under ATAK Settings. */
    static final String KEY_PLACES = "casualtykit.handover_places";

    static List<String> places() { return HandoverTeams.parse(prefs().getString(KEY_PLACES, "")); }

    static void setPlaces(String text) { prefs().edit().putString(KEY_PLACES, HandoverTeams.join(HandoverTeams.parse(text))).apply(); }

    /** A device on the network: its callsign, its uid and whether it reported recently. */
    static final class Peer {
        final String callsign, uid;
        final boolean current;
        Peer(String callsign, String uid, boolean current) { this.callsign = callsign; this.uid = uid; this.current = current; }
    }

    /**
     * The other devices in the ATAK contacts that reported recently (current first, then stale),
     * by callsign. Groups, chat rooms, this device, contacts without a marker and contacts that
     * stopped reporting are left out.
     */
    static List<Peer> peers() {
        List<Peer> current = new ArrayList<>(), stale = new ArrayList<>();
        try {
            String me = MapView.getDeviceUid();
            for (Contact c : Contacts.getInstance().getAllContacts()) {
                // A device has a marker on the map; entries such as "All Chat Rooms" and
                // contacts deleted from the map have none.
                if (!(c instanceof IndividualContact) || ((IndividualContact) c).getMapItem() == null) continue;
                String uid = c.getUID(), name = c.getName();
                if (uid == null || name == null || name.trim().isEmpty() || uid.equals(me)) continue;
                Contact.UpdateStatus st = c.getUpdateStatus();
                if (st == Contact.UpdateStatus.CURRENT) current.add(new Peer(name.trim(), uid, true));
                else if (st == Contact.UpdateStatus.STALE) stale.add(new Peer(name.trim(), uid, false));
            }
        } catch (RuntimeException e) {
            // The contacts are ATAK's; without them the list and typing still work.
        }
        java.util.Comparator<Peer> byName = (a, b) -> a.callsign.compareToIgnoreCase(b.callsign);
        java.util.Collections.sort(current, byName);
        java.util.Collections.sort(stale, byName);
        current.addAll(stale);
        return current;
    }
}
