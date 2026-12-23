package io.github.vipersq.casualtykit.core.store;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.Photo;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;
import io.github.vipersq.casualtykit.core.crdt.CardCot;

/**
 * Edits of one card that are not saved yet. It stays on this device: it is no part of the card and
 * is never sent. It holds what the form held and the card the form was opened on, so the edits can
 * later be moved onto the card as it is then ({@link io.github.vipersq.casualtykit.core.crdt.Rebase}).
 */
public final class Draft {
    public final String uid;
    /** The card the edit started from, as {@link CardCot} writes it; empty for a card never saved. */
    public final String base;
    /** What the form held, as {@link #textOf} writes it. */
    public final String form;
    /** Values picked for conflicts of the card. */
    public final Map<String, String> picks;
    /** The card was never saved: the draft is all there is of it. */
    public final boolean isNew;
    public final long created, updated;
    private Casualty shown;
    private Set<String> photos;

    public Draft(String uid, String base, String form, Map<String, String> picks, boolean isNew, long created, long updated) {
        this.uid = uid; this.base = base; this.form = form;
        this.picks = Collections.unmodifiableMap(new TreeMap<>(picks));
        this.isNew = isNew; this.created = created; this.updated = updated;
    }

    /**
     * What a form holds, as a draft keeps it. The revision, the editor and the time of the last
     * save are left out, as they are no part of what is edited.
     */
    public static String textOf(Casualty c) {
        int rev = c.rev;
        long updated = c.updated;
        String editor = c.editor;
        c.rev = 0; c.updated = 0; c.editor = "";
        try { return CotCodec.toCot(c, 0L, 0L); }
        finally { c.rev = rev; c.updated = updated; c.editor = editor; }
    }

    /** A new form holding what was edited. Throws when it cannot be read. */
    public Casualty casualty() {
        Casualty c = CotCodec.casualtyFromCot(form);
        if (c == null || !c.uid.equals(uid)) throw new IllegalStateException("draft of " + uid + " cannot be read");
        return c;
    }

    /** The casualty for a row of the list; the same object each time and not to be changed. */
    public synchronized Casualty shown() {
        if (shown == null) shown = casualty();
        return shown;
    }

    /** The card the edit started from. Throws when it cannot be read. */
    public Card baseCard() {
        if (isNew) return new Card(uid);
        Card c = CardCot.fromCot(base);
        if (c == null || !c.uid.equals(uid)) throw new IllegalStateException("the card of the draft of " + uid + " cannot be read");
        return c;
    }

    /**
     * The photos only this draft needs the files of, by hash: those on its form that the card did
     * not have when the edit started. The others belong to the card, and go when it loses them.
     */
    public synchronized Set<String> photos() {
        if (photos != null) return photos;
        // Asked at every change of a form, most of which have no photo: then nothing is read.
        if (!form.contains("<att ")) return photos = Collections.emptySet();
        Set<String> out = new HashSet<>();
        for (Photo p : shown().photos) out.add(p.sha);
        if (!out.isEmpty() && !isNew) {
            // Without the card it is not known whose they are, so they are kept.
            try { for (Photo p : CardBridge.project(baseCard()).photos) out.remove(p.sha); } catch (RuntimeException ignored) { }
        }
        return photos = Collections.unmodifiableSet(out);
    }

    /** Picks as text: every name and value with its length in front, so any text can be in them. */
    public static String encode(Map<String, String> picks) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : new TreeMap<>(picks).entrySet())
            for (String s : new String[] { e.getKey(), e.getValue() }) sb.append(s.length()).append(':').append(s);
        return sb.toString();
    }

    /** The reverse of {@link #encode}. Throws when the text is no such list. */
    public static Map<String, String> decode(String text) {
        Map<String, String> out = new TreeMap<>();
        String name = null;
        for (int at = 0; at < text.length(); ) {
            int colon = text.indexOf(':', at);
            if (colon < 0) throw new IllegalArgumentException("no length in picks");
            int end = colon + 1 + Integer.parseInt(text.substring(at, colon));
            if (end <= colon || end > text.length()) throw new IllegalArgumentException("picks cut short");
            String s = text.substring(colon + 1, end);
            if (name == null) name = s; else { out.put(name, s); name = null; }
            at = end;
        }
        if (name != null) throw new IllegalArgumentException("a pick without a value");
        return out;
    }
}
