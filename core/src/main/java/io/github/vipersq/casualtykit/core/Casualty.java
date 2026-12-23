package io.github.vipersq.casualtykit.core;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** A casualty record: the content of one DD Form 1380 plus position and sync metadata. */
public class Casualty {
    public String uid = "CASKIT-" + UUID.randomUUID();
    /** Revision counter, incremented on every local edit; used to resolve sync conflicts. */
    public int rev = 1;
    public long updated;
    /** Callsign / UID of the device that made the last edit. */
    public String editor = "";
    /**
     * Incident (a disaster, an exercise or a mission) the card belongs to, set when the card is
     * created; empty when none was set. A label for filtering the list, not access control.
     */
    public String incident = "";

    public double lat, lon;
    public double hae = Double.NaN;

    /** Battle roster number, e.g. "SK1234" (initials + last 4). Used as the map label. */
    public String rosterId = "";
    public String name = "", unit = "", allergies = "", bloodType = "";
    /** {@link #MALE}, {@link #FEMALE} or empty when not known. DD1380 "SEX: M F". */
    public String sex = "";
    public static final String MALE = "M", FEMALE = "F";

    /** "M" or "F" from any case, else empty. */
    public static String sexOf(String v) {
        String t = v == null ? "" : v.trim().toUpperCase(java.util.Locale.ROOT);
        return MALE.equals(t) || FEMALE.equals(t) ? t : "";
    }
    public Tccc.Nationality nationality = Tccc.Nationality.US_MILITARY;
    /**
     * Country within a non-US nationality, as an ISO 3166 alpha-2 code such as "TW"; empty when not
     * given. The 9-line still reports {@link #nationality}, so other tools see C or D as before.
     */
    public String country = "";
    public Tccc.Precedence precedence = Tccc.Precedence.ROUTINE;
    public Tccc.PatientType patientType = Tccc.PatientType.AMBULATORY;
    public Tccc.Status status = Tccc.Status.ACTIVE;

    public long timeOfInjury;
    public Set<Tccc.Mechanism> mechanisms = EnumSet.noneOf(Tccc.Mechanism.class);
    public String mechanismOther = "";
    public List<Injury> injuries = new ArrayList<>();
    /** Burned area entered directly (e.g. by the palm method), in percent; negative when not given. Overrides the sum of burns. */
    public double tbsaEstimate = -1;
    public List<Vitals> vitals = new ArrayList<>();
    public List<Treatment> treatments = new ArrayList<>();
    /** Oldest first, each file once. Copied, stored and compared with the rest: see {@code CardBridge.applyEdit}. */
    public List<Photo> photos = new ArrayList<>();
    public String notes = "";
    public String firstResponder = "";

    public String label() { return rosterId.isEmpty() ? "CAS-" + uid.substring(uid.length() - 4).toUpperCase(java.util.Locale.ROOT) : rosterId; }

    public Vitals latestVitals() {
        Vitals best = null;
        for (Vitals v : vitals) if (best == null || v.time >= best.time) best = v;
        return best;
    }

    /** The tourniquet that has been on longest, or null. Drives the "time on" display. */
    public Treatment earliestTourniquet() {
        Treatment best = null;
        for (Treatment t : treatments) if (t.isTourniquet() && (best == null || t.time < best.time)) best = t;
        return best;
    }

    /** Call after any local edit so other devices accept the change. */
    public void touch(long now, String editorCallsign) { rev++; updated = now; editor = editorCallsign == null ? "" : editorCallsign; }

    /**
     * True when {@code now}, the stored record, is no longer the version {@code base} that an edit
     * started from. False when there is no stored record, as for a new card.
     */
    public static boolean changedSince(Casualty base, Casualty now) {
        return now != null && (now.rev != base.rev || now.updated != base.updated || !now.editor.equals(base.editor));
    }

    /** True when {@code other} should replace this record: higher revision wins, then the later edit, then editor name. */
    public boolean isSupersededBy(Casualty other) {
        if (other.rev != rev) return other.rev > rev;
        if (other.updated != updated) return other.updated > updated;
        return other.editor.compareTo(editor) > 0;
    }
}
