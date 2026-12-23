package io.github.vipersq.casualtykit.core.crdt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import io.github.vipersq.casualtykit.core.Casualty;

/**
 * Edits not saved yet, moved onto the card as it is now: what the user changed stays, what arrived
 * meanwhile shows where they changed nothing, and what both sides changed to different values is a
 * {@link Clash} for the user to settle.
 *
 * <p>A clash left open does not lose either value. {@link #seen} then gives a card on which that
 * item is as it was before the other side wrote it, so {@link CardBridge#applyEdit} records the
 * user's value next to the other one, and the card is marked to confirm.
 */
public final class Rebase {
    /** Writes the edits on the working copy; never stored or sent. */
    private static final String DRAFT = "draft";

    /** A value the other side wrote, and who and when. */
    public static final class Theirs {
        public final String value, author;
        public final long time;
        Theirs(String value, String author, long time) { this.value = value; this.author = author; this.time = time; }
    }

    /** One item both sides changed: a field name, {@link Card#WHAT_STATUS} or {@link Card#WHAT_PRECEDENCE}. */
    public static final class Clash {
        public final String what, mine;
        public final List<Theirs> theirs;
        /** What the item was before either side changed it. */
        private final String before;
        private boolean settled;
        Clash(String what, String mine, String before, List<Theirs> theirs) {
            this.what = what; this.mine = mine; this.before = before; this.theirs = Collections.unmodifiableList(theirs);
        }

        /** Both texts, for free text such as the notes; text both sides started from is there once. */
        public String both() {
            StringBuilder sb = new StringBuilder(mine);
            for (Theirs t : theirs) {
                boolean grown = !before.isEmpty() && mine.startsWith(before) && t.value.startsWith(before);
                String add = (grown ? t.value.substring(before.length()) : t.value).trim();
                if (!add.isEmpty()) sb.append(sb.length() == 0 ? "" : "\n").append(add);
            }
            return sb.toString();
        }
    }

    /** The card as it is now. */
    public final Card fresh;
    /** What the screen shows: the card as it is now with the user's edits. */
    public final Casualty form;
    public final List<Clash> clashes;
    /** Fields, assessments and kinds of records the other side changed and the user did not. */
    public final List<String> updated;
    /** The burned area estimates others wrote while the user changed it too; the user's own is kept. */
    public final List<Theirs> otherTbsa;
    /** The user has changes that are not saved. */
    public final boolean edited;
    private final Card base;
    private final Map<String, String> kept = new HashMap<>();

    /**
     * {@code mine} and {@code picks} are what the screen holds, {@code base} the card it opened on
     * (or {@link #seen} of an earlier rebase) and {@code fresh} the card as it is stored now.
     */
    public Rebase(Card base, Casualty mine, Map<String, String> picks, Card fresh, long now) {
        this.base = base;
        this.fresh = fresh;
        Card draft = fresh.copy();
        CardBridge.applyEdit(draft, base, mine, DRAFT, "", now, picks);
        edited = !draft.canonical().equals(fresh.canonical());
        form = CardBridge.project(draft);
        Casualty was = CardBridge.project(base), is = CardBridge.project(fresh);
        List<Clash> cl = new ArrayList<>();
        List<String> up = new ArrayList<>();
        for (String what : items()) {
            String before = CardBridge.value(was, what), after = CardBridge.value(mine, what), pick = picks.get(what);
            boolean picked = pick != null && valuesOf(base, what).contains(pick) && valuesOf(base, what).size() > 1;
            // The screens do not edit the position.
            boolean changed = !what.equals(Card.POS) && (picked || !after.equals(before));
            if (!changed) {
                if (!CardBridge.value(is, what).equals(before)) up.add(what);
                continue;
            }
            String value = after.equals(before) ? pick : after;
            CardBridge.setValue(form, what, value);
            List<Theirs> theirs = theirs(draft, what, value);
            if (!theirs.isEmpty()) cl.add(new Clash(what, value, before, theirs));
            else if (picked && valuesOf(fresh, what).contains(pick)) kept.put(what, pick);
        }
        for (Map.Entry<String, String> p : picks.entrySet()) {
            String what = p.getKey();
            if (!onForm(what) && valuesOf(base, what).size() > 1 && valuesOf(fresh, what).size() > 1 && valuesOf(fresh, what).contains(p.getValue()))
                kept.put(what, p.getValue());
        }
        for (String kind : new String[] { Entry.VITALS, Entry.TX, Entry.WOUND, Entry.BURN, Entry.ATT })
            if (!ids(base, kind).equals(ids(fresh, kind))) up.add(kind);
        List<Theirs> area = new ArrayList<>();
        if (mine.tbsaEstimate != was.tbsaEstimate) {
            form.tbsaEstimate = mine.tbsaEstimate;
            Card alone = new Card(fresh.uid);
            CardBridge.applyEdit(alone, alone.copy(), mine, DRAFT, "", now);
            Entry own = Card.latest(alone.heads(Card.WHAT_TBSA));
            area = theirs(draft, Card.WHAT_TBSA, own == null ? "" : own.get("v"));
        } else if (is.tbsaEstimate != was.tbsaEstimate) up.add(Card.WHAT_TBSA);
        clashes = Collections.unmodifiableList(cl);
        updated = Collections.unmodifiableList(up);
        otherTbsa = Collections.unmodifiableList(area);
    }

    /** The user chose {@code value} for a clash, one of the values or another: the form shows it, and saving settles it. */
    public void settle(Clash clash, Casualty on, String value) {
        CardBridge.setValue(on, clash.what, value);
        clash.settled = true;
    }

    /** Whether a clash is still open: nothing was chosen, and the form still holds the user's own value. */
    public boolean open(Clash clash, Casualty now) {
        return !clash.settled && CardBridge.value(now, clash.what).equals(clash.mine);
    }

    /**
     * The card to save {@code now} against: the card this was made with, except that an open clash
     * is as the user saw it when they wrote their value.
     */
    public Card seen(Casualty now) {
        Set<String> open = openOn(now);
        return open.isEmpty() ? fresh : fresh.withItemsOf(base, open);
    }

    /**
     * Whether the screens hold the item. Not the position, which they do not edit, nor a field only
     * a later version knows: a card can carry any field name. A conflict on those is settled by the
     * pick alone.
     */
    public static boolean onForm(String what) { return !what.equals(Card.POS) && items().contains(what); }

    /** What a form holds for an item, see {@link #onForm}; empty for one it does not hold. */
    public static String valueOn(Casualty form, String what) { return onForm(what) ? CardBridge.value(form, what) : ""; }

    /** Puts a value picked for a conflict on a form, when the form holds the item. */
    public static void putOn(Casualty form, String what, String value) {
        if (onForm(what)) CardBridge.setValue(form, what, value);
    }

    /** The values of an item that are in conflict on {@code card}, with the last to write each; empty when there is no conflict. */
    public static List<Theirs> conflict(Card card, String what) {
        List<Theirs> out = new ArrayList<>();
        List<String> values = valuesOf(card, what);
        if (values.size() < 2) return out;
        for (String v : values) {
            Theirs by = new Theirs(v, "", 0);
            if (assessed(what)) {
                for (Entry e : card.heads(what))
                    if (!Card.isAuto(e) && v.equals(e.get("v")) && e.time >= by.time) by = new Theirs(v, CardBridge.author(card, e), e.time);
            } else for (FieldValue w : card.written(what))
                if (v.equals(w.value)) { by = new Theirs(v, card.callsignOf(w.dot.device), w.time); break; }
            out.add(by);
        }
        return out;
    }

    /**
     * The picks to save a form with: for each item picked, what the form holds now, so a value
     * typed or chosen after the pick counts and not the pick before it.
     */
    public static Map<String, String> picksOn(Casualty form, Map<String, String> picks) {
        Map<String, String> out = new HashMap<>(picks);
        for (Map.Entry<String, String> e : out.entrySet())
            if (onForm(e.getKey())) e.setValue(CardBridge.value(form, e.getKey()));
        return out;
    }

    /**
     * Whether a settled clash also answers a conflict on the card as it is now. Saving then changes
     * the card even when the form holds the value the card shows.
     */
    public boolean answersConflict(Casualty now) {
        for (Clash c : clashes) if (!open(c, now) && valuesOf(fresh, c.what).size() > 1) return true;
        return false;
    }

    /** The items of the clashes still open on {@code now}. */
    public Set<String> openOn(Casualty now) {
        Set<String> out = new TreeSet<>();
        for (Clash c : clashes) if (open(c, now)) out.add(c.what);
        return out;
    }

    /** The picks to save {@code now} with: {@code picks} for what is no clash, and what the form holds for each clash. */
    public Map<String, String> picks(Casualty now, Map<String, String> picks) {
        Map<String, String> out = picksOn(now, picks);
        for (Clash c : clashes) out.put(c.what, CardBridge.value(now, c.what));
        return out;
    }

    /** Picks made before that still answer a conflict on the card as it is now. */
    public Map<String, String> keptPicks() { return new HashMap<>(kept); }

    private static List<String> items() {
        List<String> out = new ArrayList<>(CardBridge.fieldsOf(new Casualty()).keySet());
        out.add(Card.WHAT_STATUS);
        out.add(Card.WHAT_PRECEDENCE);
        return out;
    }

    private static boolean assessed(String what) { return what.equals(Card.WHAT_STATUS) || what.equals(Card.WHAT_PRECEDENCE); }

    private static List<String> valuesOf(Card card, String what) {
        return assessed(what) ? card.conflicting(what) : card.fieldValues(what);
    }

    /** What others wrote on {@code draft} for {@code what} that the user's value did not replace and that differs from it. */
    private static List<Theirs> theirs(Card draft, String what, String mine) {
        Map<String, Theirs> out = new LinkedHashMap<>();
        if (assessed(what) || what.equals(Card.WHAT_TBSA)) {
            for (Entry e : draft.heads(what))
                if (!Card.isAuto(e) && !(e.dot != null && DRAFT.equals(e.dot.device)))
                    add(out, mine, e.get("v"), CardBridge.author(draft, e), e.time);
        } else for (FieldValue v : draft.written(what))
            if (!DRAFT.equals(v.dot.device)) add(out, mine, v.value, draft.callsignOf(v.dot.device), v.time);
        return new ArrayList<>(out.values());
    }

    private static void add(Map<String, Theirs> out, String mine, String value, String author, long time) {
        if (!value.equals(mine) && !out.containsKey(value)) out.put(value, new Theirs(value, author, time));
    }

    private static Set<String> ids(Card card, String kind) {
        Set<String> out = new TreeSet<>();
        for (Entry e : card.live(kind)) out.add(e.id());
        return out;
    }
}
