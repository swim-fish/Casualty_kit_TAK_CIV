package io.github.vipersq.casualtykit.core.store;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Injury;
import io.github.vipersq.casualtykit.core.Nationalities;
import io.github.vipersq.casualtykit.core.Photo;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Treatment;
import io.github.vipersq.casualtykit.core.Vitals;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;
import io.github.vipersq.casualtykit.core.crdt.Entry;

/**
 * What the list, the board, the search, the overview and the map need of one stored card, kept
 * next to its event so that a start does not decode every event: the casualty as
 * {@link CardBridge#project} shows it, and the card's handovers and conflicts.
 * <p>
 * A summary is only ever made from a full card or casualty, by {@link #of(Card)} or
 * {@link #of(Casualty)}, and stored in the same write as its event. It is for listing, counting
 * and searching; a card that is opened, merged, edited or sent is decoded from its event. The
 * form of an opened card is a copy of the casualty here, so it has to hold all of it.
 */
public final class Summary {
    /** Raised whenever the encoding or what a summary holds changes; older summaries are made again. */
    public static final int VERSION = 4;

    /** How every encoded summary of this {@link #VERSION} begins. */
    public static String prefix() { W w = new W(); w.s("S" + VERSION); return w.out.toString(); }

    /** The casualty as listed; null for a withdrawn card, which is not listed. */
    public final Casualty casualty;
    /** True for a withdrawn card. */
    public final boolean voided;
    /**
     * The card gives no nationality, so the device's default is shown. The default is applied when
     * the summary is read, not stored, so changing it does not make summaries stale.
     */
    public final boolean nationalityMissing;
    /** The team of the latest handover; empty when there is none. */
    public final String handedTo;
    /** The device that made the latest handover; empty when there is none. */
    public final String handedBy;
    /** True when the card has something people have to settle; see {@link #conflicts}. */
    public final boolean conflict;
    /** Every handover on the card, for the teams and places offered next time. */
    public final List<Handover> handovers;
    /** True for a card that merges; only those have a {@link #state}. */
    public final boolean merges;
    /** {@link io.github.vipersq.casualtykit.core.crdt.Digest#state} of the card, for the digest (ADR 0002). */
    public final int state;

    /** One handover: when, to which team, at which place. */
    public static final class Handover {
        public final long time;
        public final String to, at;
        public Handover(long time, String to, String at) { this.time = time; this.to = to; this.at = at; }
        /** "to" for the team, "at" for the place. */
        public String get(String attr) { return "at".equals(attr) ? at : to; }
    }

    private Summary(Casualty casualty, boolean voided, boolean nationalityMissing, String handedTo, String handedBy,
                    boolean conflict, List<Handover> handovers, boolean merges, int state) {
        this.casualty = casualty;
        this.voided = voided;
        this.nationalityMissing = nationalityMissing;
        this.handedTo = handedTo;
        this.handedBy = handedBy;
        this.conflict = conflict;
        this.handovers = Collections.unmodifiableList(handovers);
        this.merges = merges;
        this.state = state;
    }

    /** The photos this card needs the files of, by hash; none for a withdrawn one. */
    public Set<String> photos() {
        Set<String> out = new HashSet<>();
        if (casualty != null) for (Photo p : casualty.photos) out.add(p.sha);
        return out;
    }

    /** The summary of a card that merges. */
    public static Summary of(Card card) {
        int state = io.github.vipersq.casualtykit.core.crdt.Digest.state(card);
        if (card.isVoided()) return new Summary(null, true, false, "", "", false, new ArrayList<Handover>(), true, state);
        Entry last = Card.latest(card.handovers());
        List<Handover> hs = new ArrayList<>();
        for (Entry e : card.live(Entry.HANDOVER)) hs.add(new Handover(e.time, e.get("to"), e.get("at")));
        return new Summary(CardBridge.project(card), false, !card.has(CardBridge.NATIONALITY),
                last == null ? "" : last.get("to"), last == null || last.dot == null ? "" : last.dot.device,
                !conflicts(card).isEmpty(), hs, true, state);
    }

    /**
     * The summary of a stored event of this kind, made the same way as when the event was stored;
     * null when the event holds no casualty.
     */
    public static Summary fromEvent(CardStorage.Kind kind, String event) {
        if (event == null) return null;
        if (kind == CardStorage.Kind.CRDT) {
            Card card = io.github.vipersq.casualtykit.core.crdt.CardCot.fromCot(event);
            return card == null ? null : of(card);
        }
        Casualty c = io.github.vipersq.casualtykit.core.CotCodec.casualtyFromCot(event);
        return c == null ? null : of(c);
    }

    /** The summary of an earlier or a newer version's casualty: no handovers, no conflicts. */
    public static Summary of(Casualty c) {
        return new Summary(c, false, false, "", "", false, new ArrayList<Handover>(), false, 0);
    }

    /** Names of what people have to settle on a card: fields, {@code status}, {@code precedence}, handovers. */
    public static List<String> conflicts(Card card) {
        List<String> out = new ArrayList<>(card.conflictingFields());
        if (card.conflict(Card.WHAT_STATUS)) out.add(Card.WHAT_STATUS);
        if (card.conflict(Card.WHAT_PRECEDENCE)) out.add(Card.WHAT_PRECEDENCE);
        if (card.handovers().size() > 1) out.add(Entry.HANDOVER);
        return out;
    }

    /**
     * The teams (or, with {@code attr} "at", the places) of these handovers, the most recent first,
     * at most {@code max}, leaving out those in {@code except}; as
     * {@link io.github.vipersq.casualtykit.core.crdt.HandoverTeams#recent}.
     */
    public static List<String> recent(Iterable<Summary> all, String attr, int max, List<String> except) {
        List<Handover> hs = new ArrayList<>();
        for (Summary s : all) if (s != null && !s.voided) hs.addAll(s.handovers);
        Collections.sort(hs, (a, b) -> Long.compare(b.time, a.time));
        Set<String> seen = new HashSet<>();
        if (except != null) for (String t : except) seen.add(key(t));
        List<String> out = new ArrayList<>();
        for (Handover h : hs) {
            if (out.size() >= max) break;
            String t = h.get(attr).trim();
            if (!t.isEmpty() && seen.add(key(t))) out.add(t);
        }
        return out;
    }

    private static String key(String t) { return t == null ? "" : t.trim().toLowerCase(Locale.ROOT); }

    // ------------------------------------------------------------------ encoding

    /**
     * The stored form: a version tag, then each value as {@code length:text}, or {@code -} for none.
     * Lengths make it safe for any text; it is read back without parsing XML.
     */
    public String encode() {
        W w = new W();
        w.s("S" + VERSION);
        w.b(voided); w.b(nationalityMissing); w.s(handedTo); w.s(handedBy); w.b(conflict);
        w.i(handovers.size());
        for (Handover h : handovers) { w.l(h.time); w.s(h.to); w.s(h.at); }
        w.b(merges); w.i(state);
        Casualty c = casualty;
        w.b(c != null);
        if (c != null) {
            w.s(c.uid); w.i(c.rev); w.l(c.updated); w.s(c.editor); w.s(c.incident);
            w.d(c.lat); w.d(c.lon); w.d(c.hae);
            w.s(c.rosterId); w.s(c.name); w.s(c.unit); w.s(c.allergies); w.s(c.bloodType); w.s(c.sex);
            // A nationality from the device's default is not stored: it is applied when read.
            w.e(nationalityMissing ? null : c.nationality); w.s(nationalityMissing ? "" : c.country); w.e(c.precedence); w.e(c.patientType); w.e(c.status);
            w.l(c.timeOfInjury);
            w.i(c.mechanisms.size());
            for (Tccc.Mechanism m : c.mechanisms) w.e(m);
            w.s(c.mechanismOther);
            w.i(c.injuries.size());
            for (Injury j : c.injuries) { w.s(j.location); w.s(j.type); w.f(j.x); w.f(j.y); w.s(j.view); w.d(j.burnPct); w.e(j.burnDepth); }
            w.d(c.tbsaEstimate);
            w.i(c.vitals.size());
            for (Vitals v : c.vitals) {
                w.l(v.time); w.n(v.pulse); w.n(v.systolic); w.n(v.diastolic); w.n(v.respRate); w.n(v.spo2); w.n(v.pain);
                w.e(v.avpu); w.s(v.source);
            }
            w.i(c.treatments.size());
            for (Treatment t : c.treatments) { w.l(t.time); w.e(t.group); w.s(t.code); w.s(t.detail); }
            w.i(c.photos.size());
            for (Photo p : c.photos) { w.l(p.time); w.s(p.sha); w.l(p.size); w.i(p.width); w.i(p.height); w.s(p.caption); }
            w.s(c.notes); w.s(c.firstResponder);
        }
        return w.out.toString();
    }

    /**
     * Reads a stored summary; null when it is of another version or cannot be read, so the caller
     * makes it again from the event. A missing nationality gets the device's current default.
     */
    public static Summary decode(String text) {
        if (text == null) return null;
        try {
            R r = new R(text);
            if (!("S" + VERSION).equals(r.s())) return null;
            boolean voided = r.b(), natMissing = r.b();
            String handedTo = r.s(), handedBy = r.s();
            boolean conflict = r.b();
            int nh = r.i();
            List<Handover> hs = new ArrayList<>(nh);
            for (int k = 0; k < nh; k++) hs.add(new Handover(r.l(), r.s(), r.s()));
            boolean merges = r.b();
            int state = r.i();
            Casualty c = null;
            if (r.b()) {
                c = new Casualty();
                c.uid = r.s(); c.rev = r.i(); c.updated = r.l(); c.editor = r.s(); c.incident = r.s();
                c.lat = r.d(); c.lon = r.d(); c.hae = r.d();
                c.rosterId = r.s(); c.name = r.s(); c.unit = r.s(); c.allergies = r.s(); c.bloodType = r.s(); c.sex = Casualty.sexOf(r.s());
                Tccc.Nationality nat = r.e(Tccc.Nationality.class);
                if (nat != null) c.nationality = nat;
                c.country = r.s();
                c.precedence = r.e(Tccc.Precedence.class); c.patientType = r.e(Tccc.PatientType.class);
                c.status = r.e(Tccc.Status.class);
                c.timeOfInjury = r.l();
                int nm = r.i();
                c.mechanisms = EnumSet.noneOf(Tccc.Mechanism.class);
                for (int k = 0; k < nm; k++) c.mechanisms.add(r.e(Tccc.Mechanism.class));
                c.mechanismOther = r.s();
                int ni = r.i();
                for (int k = 0; k < ni; k++) {
                    Injury j = new Injury(r.s(), r.s());
                    j.x = r.f(); j.y = r.f(); j.view = r.s(); j.burnPct = r.d(); j.burnDepth = r.e(Tccc.BurnDepth.class);
                    c.injuries.add(j);
                }
                c.tbsaEstimate = r.d();
                int nv = r.i();
                for (int k = 0; k < nv; k++) {
                    Vitals v = new Vitals(r.l());
                    v.pulse = r.n(); v.systolic = r.n(); v.diastolic = r.n(); v.respRate = r.n(); v.spo2 = r.n(); v.pain = r.n();
                    v.avpu = r.e(Tccc.Avpu.class); v.source = r.s();
                    c.vitals.add(v);
                }
                int nt = r.i();
                for (int k = 0; k < nt; k++) {
                    Treatment t = new Treatment();
                    t.time = r.l(); t.group = r.e(Tccc.March.class); t.code = r.s(); t.detail = r.s();
                    c.treatments.add(t);
                }
                int np = r.i();
                for (int k = 0; k < np; k++) c.photos.add(new Photo(r.l(), r.s(), r.l(), r.i(), r.i(), r.s()));
                c.notes = r.s(); c.firstResponder = r.s();
                if (natMissing) Nationalities.applyMissing(c);
            }
            if (!r.atEnd()) return null;
            return new Summary(c, voided, natMissing, handedTo, handedBy, conflict, hs, merges, state);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static final class W {
        final StringBuilder out = new StringBuilder(512);
        void s(String v) { if (v == null) out.append('-'); else out.append(v.length()).append(':').append(v); }
        void b(boolean v) { s(v ? "1" : "0"); }
        void i(int v) { s(Integer.toString(v)); }
        void l(long v) { s(Long.toString(v)); }
        void d(double v) { s(Double.toString(v)); }
        void f(float v) { s(Float.toString(v)); }
        void n(Integer v) { s(v == null ? null : v.toString()); }
        void e(Enum<?> v) { s(v == null ? null : v.name()); }
    }

    private static final class R {
        final String in;
        int at;
        R(String in) { this.in = in; }
        boolean atEnd() { return at == in.length(); }
        String s() {
            if (in.charAt(at) == '-') { at++; return null; }
            int colon = in.indexOf(':', at);
            int len = Integer.parseInt(in.substring(at, colon));
            String v = in.substring(colon + 1, colon + 1 + len);
            at = colon + 1 + len;
            return v;
        }
        String str() { String v = s(); if (v == null) throw new IllegalStateException("missing value"); return v; }
        boolean b() { return "1".equals(str()); }
        int i() { return Integer.parseInt(str()); }
        long l() { return Long.parseLong(str()); }
        double d() { return Double.parseDouble(str()); }
        float f() { return Float.parseFloat(str()); }
        Integer n() { String v = s(); return v == null ? null : Integer.valueOf(v); }
        <T extends Enum<T>> T e(Class<T> type) { String v = s(); return v == null ? null : Enum.valueOf(type, v); }
    }
}
