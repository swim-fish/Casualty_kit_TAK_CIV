package io.github.vipersq.casualtykit.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Which cards this device sent lately, so it can send them again when its server link comes back.
 *
 * ATAK drops what is sent while no server is connected, and TAK Server keeps nothing for a device
 * that was away. A link can also look connected for minutes after it died, so what was sent just
 * before ATAK noticed is lost too. When the link comes back, every card sent from
 * {@link #GRACE_MS} before the link went down until now is sent again. Devices that already hold
 * the card find nothing new in it and stay silent, so a card sent once too often costs one message.
 *
 * Only this device's own edits are listed: a reply to a device that is behind, or a card sent again
 * after an outage, is not, so a card is not sent again after every later outage.
 */
public final class SendLog {
    /** How long a link may look connected after it died. */
    public static final long GRACE_MS = 10L * 60 * 1000;

    private final Map<String, Long> sent = new HashMap<>();
    /** When the link was seen going down, or null while it is up. */
    private Long downSince;

    /** The card was sent at {@code now}. */
    public synchronized void sent(String uid, long now) {
        if (uid == null || uid.isEmpty()) return;
        Long was = sent.get(uid);
        if (was == null || was < now) sent.put(uid, now);
    }

    /** The link went down, or may have: kept from the first time until the link is back. */
    public synchronized void down(long now) {
        if (downSince == null) downSince = now;
    }

    public synchronized boolean isDown() { return downSince != null; }

    /**
     * The link is back. Returns the cards to send again, in uid order, and forgets the outage.
     * Returns nothing when no outage was seen.
     */
    public synchronized List<String> up(long now) {
        if (downSince == null) return Collections.emptyList();
        long from = downSince - GRACE_MS;
        List<String> again = new ArrayList<>();
        for (Map.Entry<String, Long> e : sent.entrySet()) if (e.getValue() >= from) again.add(e.getKey());
        Collections.sort(again);
        downSince = null;
        // A later outage starts after now, so a card sent before now - GRACE_MS can never qualify.
        for (Iterator<Long> it = sent.values().iterator(); it.hasNext(); ) if (it.next() < now - GRACE_MS) it.remove();
        return again;
    }

    /** The card left this device. */
    public synchronized void forget(String uid) { sent.remove(uid); }

    /** How many cards are listed; for tests and logs. */
    public synchronized int size() { return sent.size(); }

    /** The log as text, to keep it over a restart. */
    public synchronized String write() {
        StringBuilder sb = new StringBuilder("# CasualtyKit send log\n");
        if (downSince != null) sb.append("down ").append(downSince).append('\n');
        List<String> uids = new ArrayList<>(sent.keySet());
        Collections.sort(uids);
        for (String uid : uids) sb.append(sent.get(uid)).append(' ').append(uid).append('\n');
        return sb.toString();
    }

    /** A log written by {@link #write}. Lines it cannot read are skipped; null gives an empty log. */
    public static SendLog read(String text) {
        SendLog log = new SendLog();
        if (text == null) return log;
        for (String line : text.split("\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int sp = line.indexOf(' ');
            if (sp <= 0) continue;
            String head = line.substring(0, sp), rest = line.substring(sp + 1).trim();
            try {
                if (head.equals("down")) log.down(Long.parseLong(rest));
                else if (!rest.isEmpty()) log.sent(rest, Long.parseLong(head));
            } catch (NumberFormatException e) {
                // skipped
            }
        }
        return log;
    }
}
