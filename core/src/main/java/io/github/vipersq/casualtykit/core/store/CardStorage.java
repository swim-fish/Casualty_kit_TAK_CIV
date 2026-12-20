package io.github.vipersq.casualtykit.core.store;

import java.util.List;

/**
 * Where the cards of this device are kept: one row per card, holding the card's CoT event exactly
 * as it was written or received. Earlier versions' and newer versions' events are kept as they
 * came, so they are still recognised after a restart.
 */
public interface CardStorage {
    /**
     * What an event holds: a card that merges; a casualty an earlier version stored on this device,
     * which becomes a card when edited or updated; a newer version's card; or a casualty a 0.6.1
     * device sent, shown read-only and never edited, merged, sent or updated (0.7 does not work
     * with 0.6.1 devices).
     */
    enum Kind { CRDT, LEGACY, NEWER, RECEIVED_OLD }

    /** One stored card. */
    final class Row {
        public final String uid;
        public final Kind kind;
        public final String event;
        /** When it was stored, in ms since 1970. */
        public final long updated;
        /** The card's {@link Summary}, encoded; null when it has not been made yet. */
        public final String summary;

        public Row(String uid, Kind kind, String event, long updated) { this(uid, kind, event, updated, null); }

        public Row(String uid, Kind kind, String event, long updated, String summary) {
            this.uid = uid;
            this.kind = kind;
            this.event = event;
            this.updated = updated;
            this.summary = summary;
        }
    }

    /** Every stored card, in no particular order. */
    List<Row> loadAll() throws Exception;

    /**
     * Every stored card for a start: a row whose summary starts with {@code summaryPrefix} (the
     * current {@link Summary} version) comes without its event, which is not needed; any other
     * row comes with its event, so its summary can be made again.
     */
    List<Row> loadForStart(String summaryPrefix) throws Exception;

    /** The event stored for {@code uid}, or null. */
    String event(String uid) throws Exception;

    /** Replaces the summaries of these cards (uid to encoded summary), in one write. */
    void setSummaries(java.util.Map<String, String> summaries) throws Exception;

    /** Stores a card, replacing what was stored for its uid. */
    void put(Row row) throws Exception;

    /** Stores several cards at once: all of them or, when it fails, none. */
    void putAll(List<Row> rows) throws Exception;

    /** Removes the card with this uid, if it is stored. */
    void remove(String uid) throws Exception;

    /** A stored value other than a card, such as the send log; null when there is none. */
    String meta(String key) throws Exception;

    void setMeta(String key, String value) throws Exception;

    /** Removes every card and every other value. */
    void removeAll() throws Exception;
}
