package io.github.vipersq.casualtykit.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What is known of one package of photos on its way to some contacts. That ATAK delivered it is not
 * that its photos were kept: only a {@link PhotoReceipt} says so, and without one within
 * {@link #ANSWER_MS} it is not known. ATAK does not always say when a contact cannot be reached, so
 * after {@link #SEND_MS} without a word that is not known either. Times are of one clock that does not go back.
 */
public final class PhotoDelivery {
    /** How long after the delivery an answer is waited for before it is said that there is none. */
    public static final long ANSWER_MS = 60_000;
    /** How long ATAK may take to say whether it delivered the package before it is said that it is not known. */
    public static final long SEND_MS = 180_000;
    /** An answer that comes later than that is still told, until this long after the delivery. */
    public static final long FORGET_MS = 10 * 60_000;

    /** {@code SENDING}: whether it arrived is not known. {@code DELIVERED}: whether the photos were kept is not known. {@code ANSWERED}: see the receipt. */
    public enum State { SENDING, FAILED, DELIVERED, ANSWERED }

    /** What to tell of the contacts it holds for alike. */
    public static final class Word {
        public final State state;
        /** Null unless {@code ANSWERED}. */
        public final PhotoReceipt receipt;
        public final List<String> contacts = new ArrayList<>();
        Word(State state, PhotoReceipt receipt) { this.state = state; this.receipt = receipt; }
    }

    private static final class To {
        State sent = State.SENDING;
        long ended;
        PhotoReceipt receipt;
        /** What was told of it, null before that. */
        State told;
        State now() { return receipt != null ? State.ANSWERED : sent; }
    }

    public final String id;
    /** How many photos are in the package. */
    public final int photos;
    private final Map<String, To> to = new TreeMap<>();
    private final long started;
    private boolean first = true;

    public PhotoDelivery(String id, int photos, Collection<String> contacts, long now) {
        started = now;
        this.id = id;
        this.photos = photos;
        for (String c : contacts) to.put(c, new To());
    }

    /** The transfer to this contact ended, as ATAK says. False when it had, or it was not sent there. */
    public synchronized boolean ended(String contact, boolean delivered, long now) {
        To t = contact == null ? null : to.get(contact);
        if (t == null || t.sent != State.SENDING) return false;
        t.sent = delivered ? State.DELIVERED : State.FAILED;
        t.ended = now;
        return true;
    }

    /** ATAK sends to these only; the others are gone. */
    public synchronized void onlyTo(Collection<String> there, long now) {
        for (Map.Entry<String, To> e : to.entrySet()) if (!there.contains(e.getKey())) ended(e.getKey(), false, now);
    }

    /** Whether ATAK is done with every contact, so that the package can go. */
    public synchronized boolean sent() {
        for (To t : to.values()) if (t.sent == State.SENDING) return false;
        return true;
    }

    /** Takes a receipt of this package from a contact it went to: the first one only, and none that speaks of more photos than were sent. */
    public synchronized boolean answer(PhotoReceipt r) {
        To t = id.equals(r.packageId) ? to.get(r.from) : null;
        if (t == null || t.receipt != null || r.total() > photos) return false;
        t.receipt = r;
        return true;
    }

    /**
     * What to tell now: at first once every contact answered, failed or had its time to, or after
     * {@link #ANSWER_MS} without those still open; then each as it comes. Each outcome is given once,
     * contacts with the same one together.
     */
    public synchronized List<Word> toTell(long now) {
        if (first && now - started < ANSWER_MS) for (To t : to.values()) if (open(t, now)) return new ArrayList<>();
        first = false;
        Map<String, Word> out = new LinkedHashMap<>();
        for (Map.Entry<String, To> e : to.entrySet()) {
            To t = e.getValue();
            if (t.now() == t.told || open(t, now)) continue;
            t.told = t.now();
            PhotoReceipt r = t.receipt;
            String same = t.told + (r == null ? "" : " " + r.kept + " " + r.waiting + " " + r.full + " " + r.noSpace + " " + r.tooMany + " " + r.unusable);
            Word w = out.get(same);
            if (w == null) out.put(same, w = new Word(t.told, r));
            w.contacts.add(e.getKey());
        }
        return new ArrayList<>(out.values());
    }

    private boolean open(To t, long now) {
        return t.now() == State.SENDING ? now - started < SEND_MS : t.now() == State.DELIVERED && now - t.ended < ANSWER_MS;
    }

    /** Whether nothing more is to come of it: all answered, or too long ago. */
    public synchronized boolean over(long now) {
        for (To t : to.values()) if (t.sent == State.SENDING || t.receipt == null && now - t.ended < FORGET_MS) return false;
        return true;
    }
}
