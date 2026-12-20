package io.github.vipersq.casualtykit.core.store;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardCot;

/**
 * Copies the cards that earlier versions of the plugin kept as one file each into a
 * {@link CardStorage}. Only copies: the files are not changed. Every event is read back and compared
 * with its file before the copy counts as done; the caller moves the files away only then.
 */
public final class Migration {
    private Migration() {}

    /** Key under {@link CardStorage#meta} that records a finished migration. */
    public static final String DONE = "migrated_from_files";
    /** Key of the send log, which was a file of its own. */
    public static final String SEND_LOG = "send_log";

    /** What a migration did. */
    public static final class Result {
        /** Files copied, by name. */
        public final List<String> copied = new ArrayList<>();
        /** Files that hold no casualty, by name: not copied, and never loaded before either. */
        public final List<String> skipped = new ArrayList<>();
        /** True when every copied event reads back exactly as its file. */
        public boolean verified;
    }

    /** What an event holds, or null when it is no casualty at all. */
    public static CardStorage.Kind kindOf(String event) {
        if (CardCot.fromCot(event) != null) return CardStorage.Kind.CRDT;
        // A newer version's card is kept whether or not it carries an earlier version's element.
        if (CardCot.hasCard(event)) return uidOf(event) == null ? null : CardStorage.Kind.NEWER;
        return CotCodec.casualtyFromCot(event) == null ? null : CardStorage.Kind.LEGACY;
    }

    /** The uid of the casualty an event describes, or null. */
    public static String uidOf(String event) {
        Card card = CardCot.fromCot(event);
        if (card != null) return card.uid;
        Casualty c = CotCodec.casualtyFromCot(event);
        if (c != null) return c.uid;
        if (!CardCot.hasCard(event)) return null;
        try {
            String uid = CotCodec.parseXml(event).getAttribute("uid");
            return uid.isEmpty() ? null : uid;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Copies {@code files} (name to content; {@code .cot} files are cards) and the send log into
     * {@code to} in one write, then reads everything back. Marks the migration done only when the
     * read-back matches. Does nothing when it is already done.
     *
     * @param modified when each file was last changed, by name; used as the time it was stored
     */
    public static Result run(Map<String, String> files, Map<String, Long> modified, String sendLog, CardStorage to) throws Exception {
        Result result = new Result();
        if (to.meta(DONE) != null) { result.verified = true; return result; }
        // What an earlier attempt that did not verify left behind is not kept: the files are the cards.
        to.removeAll();
        Map<String, CardStorage.Row> byUid = new LinkedHashMap<>();
        Map<String, String> fileOf = new LinkedHashMap<>();
        for (Map.Entry<String, String> f : files.entrySet()) {
            String name = f.getKey(), event = f.getValue();
            CardStorage.Kind kind = name.endsWith(".cot") ? kindOf(event) : null;
            String uid = kind == null ? null : uidOf(event);
            if (uid == null) { result.skipped.add(name); continue; }
            Long t = modified.get(name);
            byUid.put(uid, new CardStorage.Row(uid, kind, event, t == null ? 0 : t));
            fileOf.put(uid, name);
            result.copied.add(name);
        }
        to.putAll(new ArrayList<>(byUid.values()));
        if (sendLog != null) to.setMeta(SEND_LOG, sendLog);

        Map<String, String> back = new LinkedHashMap<>();
        for (CardStorage.Row r : to.loadAll()) back.put(r.uid, r.event);
        boolean same = true;
        for (CardStorage.Row r : byUid.values()) if (!r.event.equals(back.get(r.uid))) same = false;
        if (sendLog != null && !sendLog.equals(to.meta(SEND_LOG))) same = false;
        result.verified = same;
        if (same) to.setMeta(DONE, String.valueOf(byUid.size()));
        return result;
    }
}
