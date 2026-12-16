package io.github.vipersq.casualtykit.core.store;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.vipersq.casualtykit.core.crdt.Card;

/**
 * The cards that merge on this device. Every uid is known, but with a {@link Loader} only the
 * cards used last are held in memory; the others are decoded again from storage when needed.
 * Without a loader every card is held, as before the database.
 */
public final class CardCache {
    /** Decodes the stored card with this uid; null when there is none. */
    public interface Loader { Card load(String uid) throws Exception; }

    private final int capacity;
    private final Set<String> known = new HashSet<>();
    private final LinkedHashMap<String, Card> held;
    private Loader loader;
    private int loads;

    public CardCache(int capacity) {
        this.capacity = capacity;
        this.held = new LinkedHashMap<String, Card>(16, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Card> eldest) {
                return loader != null && size() > CardCache.this.capacity;
            }
        };
    }

    /** From now on, cards not held are decoded with {@code l}; null holds every card. */
    public synchronized void setLoader(Loader l) { loader = l; }

    /**
     * The card, decoded from storage when it is not held; null when this uid has no card that
     * merges.
     *
     * @throws IllegalStateException when the uid has a stored card that cannot be read: the
     *         caller must not go on as if there were none, or it would write over that card
     */
    public synchronized Card get(String uid) {
        Card c = held.get(uid);
        if (c != null || !known.contains(uid)) return c;
        if (loader == null) throw new IllegalStateException("card " + uid + " is known but not held");
        try {
            c = loader.load(uid);
        } catch (Exception e) {
            throw new IllegalStateException("stored card " + uid + " could not be read", e);
        }
        loads++;
        if (c == null) throw new IllegalStateException("stored card " + uid + " could not be read");
        held.put(uid, c);
        return c;
    }

    /** Holds a card that was just made, changed or decoded. */
    public synchronized void put(String uid, Card card) { known.add(uid); held.put(uid, card); }

    /** Records that a card is stored for {@code uid} without decoding it. */
    public synchronized void known(String uid) { known.add(uid); }

    public synchronized void remove(String uid) { known.remove(uid); held.remove(uid); }

    public synchronized boolean containsKey(String uid) { return known.contains(uid); }

    /** The uids of every card that merges, withdrawn ones included. */
    public synchronized Set<String> keySet() { return Collections.unmodifiableSet(new HashSet<>(known)); }

    /** The cards held in memory: all of them when there is no loader. */
    public synchronized List<Card> held() { return new ArrayList<>(held.values()); }

    public synchronized void clear() { known.clear(); held.clear(); }

    /** How many cards are held, and how often one was decoded from storage; for the debug log. */
    public synchronized String stats() { return held.size() + " of " + known.size() + " held, " + loads + " decoded"; }
}
