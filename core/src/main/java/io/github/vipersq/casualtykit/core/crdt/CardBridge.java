package io.github.vipersq.casualtykit.core.crdt;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.vipersq.casualtykit.core.Burns;
import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Injury;
import io.github.vipersq.casualtykit.core.Nationalities;
import io.github.vipersq.casualtykit.core.Photo;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Treatment;
import io.github.vipersq.casualtykit.core.Vitals;

/**
 * Between a {@link Card} and the {@link Casualty} the screens and the older CoT format use.
 *
 * <ul>
 * <li>{@link #project} gives the one casualty every device shows for a card.
 * <li>{@link #applyEdit} turns what a screen changed into edits on the card as it is now.
 * <li>{@link #absorb} takes over a casualty from a version that replaces whole cards.
 * </ul>
 */
public final class CardBridge {
    private CardBridge() {}

    public static final String ROSTER = "roster", NAME = "name", UNIT = "unit", ALLERGIES = "allergies", BLOOD = "blood",
            NATIONALITY = "nat", PATIENT_TYPE = "ptype", TIME_OF_INJURY = "toi", MECHANISM = "moi", NOTES = "notes",
            RESPONDER = "responder", INCIDENT = "incident", SEX = "sex";

    // ------------------------------------------------------------ casualty to parts

    /** The fields of a casualty as the card stores them. Values that belong together share a field. */
    static Map<String, String> fieldsOf(Casualty c) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(Card.POS, Card.coord(c.lat) + "," + Card.coord(c.lon) + (Double.isNaN(c.hae) ? "" : "," + String.format(Locale.US, "%.1f", c.hae)));
        m.put(ROSTER, c.rosterId); m.put(NAME, c.name); m.put(UNIT, c.unit); m.put(ALLERGIES, c.allergies); m.put(BLOOD, c.bloodType);
        m.put(SEX, c.sex);
        m.put(NATIONALITY, c.nationality.name() + "|" + c.country);
        m.put(PATIENT_TYPE, c.patientType.name());
        m.put(TIME_OF_INJURY, String.valueOf(c.timeOfInjury));
        StringBuilder moi = new StringBuilder();
        for (Tccc.Mechanism x : c.mechanisms) moi.append(moi.length() == 0 ? "" : ",").append(x.name());
        m.put(MECHANISM, moi + "|" + c.mechanismOther);
        m.put(NOTES, c.notes); m.put(RESPONDER, c.firstResponder); m.put(INCIDENT, c.incident);
        return m;
    }

    /** Puts a field, as {@link #fieldsOf} writes it, on a casualty. */
    private static void setField(Casualty c, String field, String v) {
        switch (field) {
            case Card.POS: {
                String[] pos = v.split(",");
                if (pos.length >= 2) { c.lat = dbl(pos[0], 0); c.lon = dbl(pos[1], 0); c.hae = pos.length > 2 ? dbl(pos[2], Double.NaN) : Double.NaN; }
                break;
            }
            case ROSTER: c.rosterId = v; break;
            case NAME: c.name = v; break;
            case UNIT: c.unit = v; break;
            case ALLERGIES: c.allergies = v; break;
            case BLOOD: c.bloodType = v; break;
            case SEX: c.sex = Casualty.sexOf(v); break;
            case NATIONALITY: {
                String[] nat = v.split("\\|", 2);
                c.nationality = Card.en(Tccc.Nationality.class, nat[0], c.nationality);
                c.country = nat.length > 1 ? nat[1] : "";
                break;
            }
            case PATIENT_TYPE: c.patientType = Card.en(Tccc.PatientType.class, v, c.patientType); break;
            case TIME_OF_INJURY: c.timeOfInjury = lng(v); break;
            case MECHANISM: {
                String[] moi = v.split("\\|", 2);
                c.mechanisms.clear();
                for (String s : moi[0].split(",")) {
                    Tccc.Mechanism m = Card.en(Tccc.Mechanism.class, s, null);
                    if (m != null) c.mechanisms.add(m);
                }
                c.mechanismOther = moi.length > 1 ? moi[1] : "";
                break;
            }
            case NOTES: c.notes = v; break;
            case RESPONDER: c.firstResponder = v; break;
            case INCIDENT: c.incident = v; break;
            default: throw new IllegalArgumentException("no such field: " + field);
        }
    }

    /** What a casualty holds for a field, {@link Card#WHAT_STATUS} or {@link Card#WHAT_PRECEDENCE}, as a card stores it. */
    static String value(Casualty c, String what) {
        if (what.equals(Card.WHAT_STATUS)) return c.status.name();
        if (what.equals(Card.WHAT_PRECEDENCE)) return c.precedence.name();
        return fieldsOf(c).get(what);
    }

    /** Puts a value, as {@link #value} gives it, on a casualty. */
    static void setValue(Casualty c, String what, String v) {
        if (what.equals(Card.WHAT_STATUS)) c.status = Card.en(Tccc.Status.class, v, c.status);
        else if (what.equals(Card.WHAT_PRECEDENCE)) c.precedence = Card.en(Tccc.Precedence.class, v, c.precedence);
        else setField(c, what, v);
    }

    /**
     * Everything a screen can change on a casualty, as text: the same for two forms that hold the
     * same. Much quicker to make than an event, as it is compared after every tap.
     */
    public static String held(Casualty c) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> f : fieldsOf(c).entrySet())
            sb.append(f.getKey()).append('=').append(f.getValue().length()).append(':').append(f.getValue()).append('\n');
        sb.append(c.status).append('|').append(c.precedence).append('|').append(tbsa(c)).append('\n');
        for (Entry e : recordsOf(c)) sb.append(e.canonical()).append('\n');
        for (Photo p : c.photos) sb.append(record(p).canonical()).append('\n');
        return sb.toString();
    }

    /** The vitals, treatments, wounds and burns of a casualty as records without a dot. Not the photos: see {@link #applyPhotos}. */
    static List<Entry> recordsOf(Casualty c) {
        List<Entry> out = new ArrayList<>();
        for (Vitals v : c.vitals) out.add(record(v));
        for (Treatment t : c.treatments) out.add(record(t));
        for (Injury i : c.injuries) out.add(record(i));
        return out;
    }

    static Entry record(Vitals v) {
        return new Entry(null, Entry.VITALS, v.time, Card.attrs(
                "pulse", str(v.pulse), "sys", str(v.systolic), "dia", str(v.diastolic), "rr", str(v.respRate),
                "spo2", str(v.spo2), "pain", str(v.pain), "avpu", v.avpu == null ? null : v.avpu.name(), "src", v.source));
    }

    static Entry record(Treatment t) {
        return new Entry(null, Entry.TX, t.time, Card.attrs("group", t.group.name(), "code", t.code, "detail", t.detail));
    }

    static Entry record(Photo p) {
        return new Entry(null, Entry.ATT, p.time, Card.attrs("sha", p.sha, "size", String.valueOf(p.size), "mime", Photo.JPEG, "kind", Photo.KIND,
                "w", String.valueOf(p.width), "h", String.valueOf(p.height), "cap", p.caption.isEmpty() ? null : p.caption));
    }

    static Entry record(Injury i) {
        boolean on = i.onDiagram();
        String view = on ? i.view : null, x = on ? String.format(Locale.US, "%.3f", i.x) : null, y = on ? String.format(Locale.US, "%.3f", i.y) : null;
        if (i.isBurn()) return new Entry(null, Entry.BURN, 0, Card.attrs("loc", i.location,
                "pct", i.burnPct >= 0 ? Burns.fmt(i.burnPct) : null, "depth", i.burnDepth == null ? null : i.burnDepth.name(),
                "view", view, "x", x, "y", y));
        return new Entry(null, Entry.WOUND, 0, Card.attrs("loc", i.location, "kind", i.type, "view", view, "x", x, "y", y));
    }

    // ------------------------------------------------------- rows on a screen

    /**
     * The record of {@code card} that a row on a screen stands for, or null for a row added on the
     * screen and not saved yet. Two devices that wrote the same thing give two records for one
     * row; the earlier one is returned, the same on every device.
     */
    public static Entry entryOf(Card card, Vitals v) { return find(card, record(v)); }
    public static Entry entryOf(Card card, Treatment t) { return find(card, record(t)); }
    public static Entry entryOf(Card card, Injury i) { return find(card, record(i)); }

    /**
     * The live records of one kind of a card, looked up by what a row shows, for a screen that
     * lists many rows: {@link #entryOf} reads the whole card for every row (LD4).
     */
    public static final class Records {
        private final Map<String, Entry> byKey;
        private Records(Map<String, Entry> byKey) { this.byKey = byKey; }
        public Entry of(Vitals v) { return get(record(v)); }
        public Entry of(Treatment t) { return get(record(t)); }
        public Entry of(Injury i) { return get(record(i)); }
        private Entry get(Entry row) { return byKey.get(row.kind + "\u0000" + key(row)); }
    }

    /** {@link Records} of these kinds ({@link Entry#VITALS}, {@link Entry#TX}, {@link Entry#WOUND}, {@link Entry#BURN}) on {@code card}. */
    public static Records records(Card card, String... kinds) {
        // The first of equal keys, as entryOf finds it.
        Map<String, Entry> m = new LinkedHashMap<>();
        for (String kind : kinds)
            for (Entry e : card.live(kind)) { String k = kind + "\u0000" + key(e); if (!m.containsKey(k)) m.put(k, e); }
        return new Records(m);
    }

    private static Entry find(Card card, Entry row) {
        String k = key(row);
        for (Entry e : card.live(row.kind)) if (key(e).equals(k)) return e;
        return null;
    }

    /**
     * The callsign of whoever wrote {@code e}; empty for no record, and for a record taken over
     * from a version that does not say who wrote what.
     */
    public static String author(Card card, Entry e) { return e == null || e.dot == null ? "" : card.callsignOf(e.dot.device); }

    /** A record of vitals as a screen lists it; also for a voided one, which no casualty holds. */
    public static Vitals vitalsOf(Entry e) {
        Vitals v = new Vitals(e.time);
        v.pulse = integer(e, "pulse"); v.systolic = integer(e, "sys"); v.diastolic = integer(e, "dia");
        v.respRate = integer(e, "rr"); v.spo2 = integer(e, "spo2"); v.pain = integer(e, "pain");
        v.avpu = Card.en(Tccc.Avpu.class, e.get("avpu"), null);
        v.source = e.attrs.get("src");
        return v;
    }

    public static Treatment treatmentOf(Entry e) {
        return new Treatment(e.time, Card.en(Tccc.March.class, e.get("group"), Tccc.March.OTHER), e.get("code"), e.get("detail"));
    }

    /** A wound or a burn assessment as a screen lists it. */
    /** The photo an attachment names; null for another kind of file, or when it names none that can be shown. */
    public static Photo photoOf(Entry e) {
        if (!Photo.KIND.equals(e.get("kind")) || !Photo.JPEG.equals(e.get("mime")) || !Photo.isSha(e.get("sha"))) return null;
        return new Photo(e.time, e.get("sha"), lng(e.get("size")), (int) Math.min(Integer.MAX_VALUE, lng(e.get("w"))),
                (int) Math.min(Integer.MAX_VALUE, lng(e.get("h"))), e.get("cap"));
    }

    public static Injury injuryOf(Entry e) {
        if (!e.kind.equals(Entry.BURN)) return place(new Injury(e.get("loc"), e.get("kind")), e);
        Injury i = place(new Injury(e.get("loc"), Burns.TYPE), e);
        i.burnPct = percent(e.get("pct"));
        i.burnDepth = Card.en(Tccc.BurnDepth.class, e.get("depth"), null);
        return i;
    }

    /**
     * What a record says, whatever its dot and whatever it replaced. Wounds and burns carry no time
     * of their own on a casualty, so the time a record of them was written is left out.
     */
    static String key(Entry e) { return Card.recordKey(e); }

    private static Map<String, Entry> keyed(List<Entry> es) {
        Map<String, Entry> m = new LinkedHashMap<>();
        for (Entry e : es) m.put(key(e), e);
        return m;
    }

    // ------------------------------------------------------------------ project

    /** The casualty every device shows for {@code card}. Conflicts show the value the card's rules pick. */
    public static Casualty project(Card card) {
        Casualty c = new Casualty();
        c.uid = card.uid;
        for (String f : fieldsOf(c).keySet()) {
            if (f.equals(NATIONALITY) && !card.has(f)) Nationalities.applyMissing(c);
            else if (!f.equals(PATIENT_TYPE) || card.has(f)) setField(c, f, card.field(f));
        }
        c.status = card.status();
        c.precedence = card.precedence();
        Entry tbsa = Card.latest(card.heads(Card.WHAT_TBSA));
        c.tbsaEstimate = tbsa == null ? -1 : percent(tbsa.get("v"));

        for (Entry e : card.live(Entry.VITALS)) c.vitals.add(vitalsOf(e));
        for (Entry e : card.live(Entry.TX)) c.treatments.add(treatmentOf(e));
        for (Entry e : card.live(Entry.ATT)) { Photo p = photoOf(e); if (p != null) c.photos.add(p); }
        for (Entry e : card.live(Entry.WOUND)) c.injuries.add(injuryOf(e));
        for (List<Entry> region : card.burns().values()) c.injuries.add(injuryOf(Card.latest(region)));
        c.rev = (int) Math.min(Integer.MAX_VALUE, card.revision());
        c.updated = card.latestTime();
        c.editor = card.lastEditor();
        return c;
    }

    private static Injury place(Injury i, Entry e) {
        if (!e.get("view").isEmpty()) i.at(e.get("view"), (float) dbl(e.get("x"), -1), (float) dbl(e.get("y"), -1));
        return i;
    }

    // --------------------------------------------------------------------- edit

    /**
     * Apply to {@code card}, as it is stored now, what a screen changed. {@code seen} is the card the
     * screen opened on (an empty card for a new casualty) and {@code after} what it held when saved.
     * What arrived in between is kept: a field or assessment that was written on both sides becomes
     * a conflict. A save settles a conflict only where the user changed the value on the screen;
     * one they did not touch stays open (see the overload with {@code picks}).
     */
    public static void applyEdit(Card card, Card seen, Casualty after, String device, String callsign, long now) {
        applyEdit(card, seen, after, device, callsign, now, java.util.Collections.<String, String>emptyMap());
    }

    /**
     * As {@link #applyEdit(Card, Card, Casualty, String, String, long)}, also settling the conflicts
     * the user settled by picking one of the values: field name, {@link Card#WHAT_STATUS} or
     * {@link Card#WHAT_PRECEDENCE}, to the stored value picked. A value typed on the screen wins
     * over a pick of the same field. A pick for something the screen showed no conflict on is ignored.
     */
    public static void applyEdit(Card card, Card seen, Casualty after, String device, String callsign, long now,
                                 Map<String, String> picks) {
        Casualty before = project(seen);
        Map<String, Entry> was = keyed(recordsOf(before)), is = keyed(recordsOf(after));
        List<Entry> added = new ArrayList<>(), removed = new ArrayList<>();
        for (Map.Entry<String, Entry> x : is.entrySet()) if (!was.containsKey(x.getKey())) added.add(x.getValue());
        for (Map.Entry<String, Entry> x : was.entrySet()) if (!is.containsKey(x.getKey())) removed.add(x.getValue());
        // A vitals or treatment row of which only the time changed had its time corrected: the old
        // record is withdrawn as retimed and the new one names it, so screens can say so.
        Map<Entry, Entry> retimed = new LinkedHashMap<>();
        for (Entry a : added) {
            if (!a.kind.equals(Entry.VITALS) && !a.kind.equals(Entry.TX)) continue;
            for (Entry r : removed) if (!retimed.containsValue(r) && r.kind.equals(a.kind) && r.attrs.equals(a.attrs)) { retimed.put(a, r); break; }
        }
        for (Entry e : added) {
            Entry old = retimed.get(e);
            if (old != null) {
                // The records the screen showed for that row, and any still in force on the card. A
                // correction made elsewhere meanwhile corrects the same records, so the two are
                // seen as corrections of one record and only one of them counts.
                java.util.Set<String> over = new java.util.TreeSet<>();
                for (Entry s : seen.live(e.kind)) if (key(s).equals(key(old))) over.add(s.id());
                for (Entry live : card.live(e.kind)) if (key(live).equals(key(old))) over.add(live.id());
                for (String id : over) card.voidEntry(device, now, id, Entry.RETIME);
                Map<String, String> a = new LinkedHashMap<>(e.attrs);
                if (!over.isEmpty()) a.put(Entry.OVER, Card.join(over));
                card.add(device, e.time, e.kind, a);
            } else if (e.kind.equals(Entry.BURN)) card.burn(device, now, e.attrs, seen);
            else card.add(device, e.kind.equals(Entry.WOUND) ? now : e.time, e.kind, e.attrs);
        }
        for (Entry e : removed) {
            if (retimed.containsValue(e)) continue;
            if (e.kind.equals(Entry.BURN)) {
                boolean reassessed = false;
                for (Entry a : is.values()) if (a.kind.equals(Entry.BURN) && a.get("loc").equals(e.get("loc"))) reassessed = true;
                if (reassessed) continue;
                // The region is no longer burned: withdraw every assessment of it the screen knew,
                // or voiding the one in force would bring back the one it replaced.
                for (Entry h : seen.live(Entry.BURN)) if (h.get("loc").equals(e.get("loc"))) card.voidEntry(device, now, h.id(), "removed");
            } else {
                for (Entry live : card.live(e.kind)) if (key(live).equals(key(e))) card.voidEntry(device, now, live.id(), "removed");
            }
        }
        applyPhotos(card, before, after, device, now);
        Map<String, String> fb = fieldsOf(before), fa = fieldsOf(after);
        // A new card says its nationality even when it is this device's default, which another
        // device need not share. On a card that exists, showing the default writes nothing.
        if (seen.equals(new Card(seen.uid))) fb.remove(NATIONALITY);
        List<String> unsettled = seen.conflictingFields();
        java.util.Set<String> written = new java.util.HashSet<>();
        for (Map.Entry<String, String> f : fa.entrySet())
            if (!f.getValue().equals(fb.get(f.getKey()))) {
                card.set(device, now, f.getKey(), f.getValue(), seen);
                written.add(f.getKey());
            }
        for (Map.Entry<String, String> p : picks.entrySet())
            if (unsettled.contains(p.getKey()) && !written.contains(p.getKey()) && seen.fieldValues(p.getKey()).contains(p.getValue()))
                card.set(device, now, p.getKey(), p.getValue(), seen);
        if (after.status != before.status) card.assess(device, now, Card.WHAT_STATUS, after.status.name(), seen);
        else if (picked(seen, picks, Card.WHAT_STATUS)) card.assess(device, now, Card.WHAT_STATUS, picks.get(Card.WHAT_STATUS), seen);
        if (after.precedence != before.precedence) card.assess(device, now, Card.WHAT_PRECEDENCE, after.precedence.name(), seen);
        else if (picked(seen, picks, Card.WHAT_PRECEDENCE)) card.assess(device, now, Card.WHAT_PRECEDENCE, picks.get(Card.WHAT_PRECEDENCE), seen);
        if (!tbsa(after).equals(tbsa(before))) card.assess(device, now, Card.WHAT_TBSA, tbsa(after), seen);
        card.callsign(device, callsign);
    }

    /**
     * The photos added, removed or given another caption between {@code before} and {@code after},
     * told apart by their file. Attachments no screen shows, as of a later version, are not touched.
     */
    private static void applyPhotos(Card card, Casualty before, Casualty after, String device, long now) {
        Map<String, Photo> was = bySha(before.photos), is = bySha(after.photos);
        for (Photo p : is.values()) {
            Photo old = was.get(p.sha);
            if (old != null && old.caption.equals(p.caption)) continue;
            List<Entry> on = card.attachmentsOf(p.sha, false);
            if (on.isEmpty()) {
                // Removed by someone meanwhile: a caption does not bring it back.
                if (old == null) card.add(device, p.time, Entry.ATT, record(p).attrs);
                continue;
            }
            // Added here and by someone else meanwhile: theirs stands, unless this one says more.
            if (old == null && p.caption.isEmpty()) continue;
            Entry shown = null;
            for (Entry e : card.live(Entry.ATT)) if (e.get("sha").equals(p.sha)) shown = e;
            if (shown == null || Photo.caption(shown.get("cap")).equals(p.caption)) continue;
            java.util.Set<String> over = new java.util.TreeSet<>();
            for (Entry e : on) { over.add(e.id()); card.voidEntry(device, now, e.id(), Entry.CAPTION); }
            // Everything else the record says stays, also what only a later version knows.
            Map<String, String> a = new LinkedHashMap<>(shown.attrs);
            if (p.caption.isEmpty()) a.remove("cap"); else a.put("cap", p.caption);
            a.put(Entry.OVER, Card.join(over));
            card.add(device, shown.time, Entry.ATT, a);
        }
        // With those a caption change replaced: a caption changed elsewhere meanwhile may build on any of them.
        for (Photo p : was.values()) if (!is.containsKey(p.sha))
            for (Entry e : card.attachmentsOf(p.sha, true)) card.voidEntry(device, now, e.id(), Entry.REMOVED);
    }

    private static Map<String, Photo> bySha(List<Photo> photos) {
        Map<String, Photo> m = new LinkedHashMap<>();
        for (Photo p : photos) if (!m.containsKey(p.sha)) m.put(p.sha, p);
        return m;
    }

    /** The user picked one of the values of an assessment the screen showed in conflict. */
    private static boolean picked(Card seen, Map<String, String> picks, String what) {
        String v = picks.get(what);
        return v != null && seen.conflict(what) && seen.conflicting(what).contains(v);
    }

    private static String tbsa(Casualty c) { return c.tbsaEstimate < 0 ? "" : Burns.fmt(Math.min(100, c.tbsaEstimate)); }

    // ------------------------------------------------------------------- absorb

    /**
     * Take over a casualty an earlier version stored on this device (see {@link #fromLegacy}). What
     * it holds that the card does not becomes records without a dot, so every device that updates
     * the same casualty adds the same records. Nothing is removed. Returns true when the card
     * changed. 0.7 no longer takes over what a 0.6.1 device sends.
     */
    public static boolean absorb(Card card, Casualty legacy) {
        String was = card.canonical();
        Casualty mine = project(card);
        // Its copy supersedes ours, so what it changed is the latest word whatever its clock says:
        // timed after everything the card knows, or a slow clock would hide its edit for good.
        long at = Math.max(legacy.updated, card.latestTime() + 1);
        Map<String, Entry> have = keyed(recordsOf(mine));
        for (Map.Entry<String, Entry> x : keyed(recordsOf(legacy)).entrySet())
            if (!have.containsKey(x.getKey())) card.observe(x.getValue().kind, x.getValue().time, x.getValue().attrs);
        Map<String, String> fm = fieldsOf(mine);
        for (Map.Entry<String, String> f : fieldsOf(legacy).entrySet()) {
            // Versions before the sex field send none; that says nothing about it, so it is not cleared.
            if (SEX.equals(f.getKey()) && f.getValue().isEmpty()) continue;
            if (!f.getValue().equals(fm.get(f.getKey()))) card.observeField(f.getKey(), at, f.getValue());
        }
        if (legacy.status != mine.status)
            card.observe(Entry.ASSESS, at, Card.attrs("what", Card.WHAT_STATUS, "v", legacy.status.name()));
        if (legacy.precedence != mine.precedence)
            card.observe(Entry.ASSESS, at, Card.attrs("what", Card.WHAT_PRECEDENCE, "v", legacy.precedence.name()));
        if (!tbsa(legacy).equals(tbsa(mine)))
            card.observe(Entry.ASSESS, at, Card.attrs("what", Card.WHAT_TBSA, "v", tbsa(legacy)));
        card.raiseRevisionAbove(legacy.rev);
        return !was.equals(card.canonical());
    }

    public static Card fromLegacy(Casualty legacy) {
        Card c = new Card(legacy.uid);
        absorb(c, legacy);
        return c;
    }

    /**
     * The stored casualties still held as an earlier version holds them: those without a card that
     * merges ({@code withCard}) and not read-only ({@code readOnly}: a newer version's card or a
     * casualty a 0.6.1 device sent), in the order given.
     */
    public static List<Casualty> oldFormat(Iterable<Casualty> stored, java.util.Set<String> withCard, java.util.Set<String> readOnly) {
        List<Casualty> out = new ArrayList<>();
        for (Casualty c : stored) if (!withCard.contains(c.uid) && !readOnly.contains(c.uid)) out.add(c);
        return out;
    }

    /**
     * Record that the marker of {@code card} was found at another place than the card says: a move
     * made on a device without the plugin. Timed just after everything the card knows, so every
     * device that sees the same event records the same thing. Returns true when recorded.
     */
    public static boolean observeMove(Card card, double lat, double lon) {
        String[] pos = card.position().split(",");
        if (pos.length < 2 || (Math.abs(dbl(pos[0], 0) - lat) < 1e-6 && Math.abs(dbl(pos[1], 0) - lon) < 1e-6)) return false;
        card.observeField(Card.POS, card.latestTime() + 1, Card.coord(lat) + "," + Card.coord(lon) + (pos.length > 2 ? "," + pos[2] : ""));
        return true;
    }

    private static String str(Integer v) { return v == null ? null : v.toString(); }
    private static Integer integer(Entry e, String a) {
        try { return e.attrs.containsKey(a) ? Integer.valueOf(e.get(a).trim()) : null; } catch (NumberFormatException x) { return null; }
    }
    private static long lng(String s) { try { return Long.parseLong(s.trim()); } catch (NumberFormatException x) { return 0; } }
    /**
     * A burned area as received, at most 100; -1, as for one not given, when it is no number. "NaN"
     * and "Infinity" parse as numbers, and nothing that adds up or writes areas can take them.
     */
    private static double percent(String s) {
        double v = dbl(s, -1);
        return Double.isNaN(v) || Double.isInfinite(v) ? -1 : Math.min(100, v);
    }
    private static double dbl(String s, double def) { try { return Double.parseDouble(s.trim()); } catch (NumberFormatException x) { return def; } }
}
