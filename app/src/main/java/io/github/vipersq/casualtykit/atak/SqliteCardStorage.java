package io.github.vipersq.casualtykit.atak;

import com.atakmap.coremap.io.IOProviderFactory;
import com.atakmap.database.CursorIface;
import com.atakmap.database.DatabaseIface;
import com.atakmap.database.StatementIface;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import io.github.vipersq.casualtykit.core.store.CardStorage;
import io.github.vipersq.casualtykit.core.store.Draft;

/**
 * The cards of this device in one SQLite database, opened through ATAK's IO provider so that the
 * storage ATAK is set up with (for example encrypted) applies to it too. One row per card holds its
 * event exactly as it was written or received; see {@link CardStorage}.
 */
final class SqliteCardStorage implements CardStorage {
    /** Bumped when the tables change; {@link #open} creates or upgrades them. */
    private static final int VERSION = 3;

    private final File file;
    private DatabaseIface db;

    SqliteCardStorage(File file) { this.file = file; }

    File file() { return file; }

    private synchronized DatabaseIface open() {
        if (db != null) return db;
        db = IOProviderFactory.createDatabase(file);
        int was = db.getVersion();
        if (was < VERSION) {
            // New databases reclaim freed pages in small slices instead of a full VACUUM;
            // auto_vacuum must be set outside a transaction and before any table is created.
            if (was < 1) db.execute("PRAGMA auto_vacuum = INCREMENTAL", null);
            db.beginTransaction();
            try {
                // 1: cards and meta. 2: a summary per card (ADR 0001 phase 2b). 3: drafts.
                if (was < 1) {
                    db.execute("CREATE TABLE IF NOT EXISTS cards (uid TEXT PRIMARY KEY, kind TEXT NOT NULL, "
                            + "event TEXT NOT NULL, updated INTEGER NOT NULL, summary TEXT)", null);
                    db.execute("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT)", null);
                } else if (was < 2) {
                    db.execute("ALTER TABLE cards ADD COLUMN summary TEXT", null);
                }
                db.execute("CREATE TABLE IF NOT EXISTS drafts (uid TEXT PRIMARY KEY, base TEXT NOT NULL, form TEXT NOT NULL, "
                        + "picks TEXT NOT NULL, is_new INTEGER NOT NULL, created INTEGER NOT NULL, updated INTEGER NOT NULL)", null);
                db.setVersion(VERSION);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
        return db;
    }

    /** Space left unused by deleted rows that is worth giving back: over half the file and over this. */
    static final long COMPACT_MIN_FREE = 5L * 1024 * 1024;
    /** Pages reclaimed per incremental slice, so reads and writes are never blocked for long. */
    private static final int INCREMENTAL_PAGES = 256;

    private long pragma(String name) {
        try (CursorIface c = open().query("PRAGMA " + name, null)) {
            return c.moveToNext() ? c.getLong(0) : 0;
        }
    }

    /**
     * Gives the space of deleted rows back to the device when most of the file is unused, which
     * happens only after thousands of cards were removed: SQLite keeps that space for new rows
     * otherwise. On databases with incremental auto-vacuum this reclaims a few hundred pages at a
     * time, releasing the lock between slices so the UI is not blocked; an older database gets
     * a single VACUUM, when {@code keepGoing} is still true, which also turns that mode on.
     * Returns {bytes before, bytes after}, or null when it was not worth it or stopped early.
     */
    long[] compactIfWorth(java.util.concurrent.atomic.AtomicBoolean keepGoing) {
        long total, mode;
        synchronized (this) {
            if (db == null || !keepGoing.get()) return null;
            long page = pragma("page_size");
            total = pragma("page_count") * page;
            long free = pragma("freelist_count") * page;
            if (free < COMPACT_MIN_FREE || free * 2 < total) return null;
            mode = pragma("auto_vacuum");
            if (mode != 2) {
                // A database from 0.7.1 or earlier: VACUUM writes it anew, and the new one takes the
                // mode set here, so this happens once and later runs go in slices.
                open().execute("PRAGMA auto_vacuum = INCREMENTAL", null);
                open().execute("VACUUM", null);
                return new long[] { total, pragma("page_count") * page };
            }
        }
        // Incremental auto-vacuum (mode 2): reclaim in small slices and yield the lock between them.
        while (keepGoing.get()) {
            long before;
            synchronized (this) {
                if (db == null) return null;
                before = pragma("freelist_count");
                if (before <= 0) break;
                // Read to the end: every step of it gives back one page, and execute() takes one step.
                try (CursorIface c = open().query("PRAGMA incremental_vacuum(" + INCREMENTAL_PAGES + ")", null)) {
                    while (c.moveToNext()) { /* no rows, only pages */ }
                }
                if (pragma("freelist_count") >= before) break;
            }
            Thread.yield();
        }
        synchronized (this) {
            if (db == null) return null;
            return new long[] { total, pragma("page_count") * pragma("page_size") };
        }
    }

    synchronized void close() {
        if (db != null) { db.close(); db = null; }
    }

    private static Kind parseKind(String s) {
        if (s == null) return null;
        try { return Kind.valueOf(s); }
        catch (IllegalArgumentException e) {
            com.atakmap.coremap.log.Log.w("CasualtyKit", "skipping stored card with unknown kind: " + s);
            return null;
        }
    }

    @Override public synchronized List<Row> loadAll() {
        List<Row> out = new ArrayList<>();
        try (CursorIface c = open().query("SELECT uid, kind, event, updated, summary FROM cards", null)) {
            while (c.moveToNext()) {
                Kind k = parseKind(c.getString(1));
                if (k != null) out.add(new Row(c.getString(0), k, c.getString(2), c.getLong(3), c.getString(4)));
            }
        }
        return out;
    }

    @Override public synchronized List<Row> loadForStart(String prefix) {
        List<Row> out = new ArrayList<>();
        // The event is read only where the summary has to be made again.
        try (CursorIface c = open().query("SELECT uid, kind, CASE WHEN substr(summary, 1, ?) = ? THEN NULL ELSE event END, "
                + "updated, summary FROM cards", new String[] { String.valueOf(prefix.length()), prefix })) {
            while (c.moveToNext()) {
                Kind k = parseKind(c.getString(1));
                if (k != null) out.add(new Row(c.getString(0), k, c.getString(2), c.getLong(3), c.getString(4)));
            }
        }
        return out;
    }

    /** The events of stored cards of a kind this version does not know, by uid; they are not listed. */
    synchronized java.util.Map<String, String> eventsOfUnknownKinds() {
        StringBuilder known = new StringBuilder();
        for (Kind k : Kind.values()) known.append(known.length() == 0 ? "'" : ", '").append(k.name()).append('\'');
        java.util.Map<String, String> out = new java.util.HashMap<>();
        try (CursorIface c = open().query("SELECT uid, event FROM cards WHERE kind NOT IN (" + known + ")", null)) {
            while (c.moveToNext()) out.put(c.getString(0), c.getString(1));
        }
        return out;
    }

    /** Debug: removes every summary, so they are all made again at the next start. */
    synchronized void clearSummaries() { open().execute("UPDATE cards SET summary = NULL", null); }

    @Override public synchronized String event(String uid) {
        try (CursorIface c = open().query("SELECT event FROM cards WHERE uid = ?", new String[] { uid })) {
            return c.moveToNext() ? c.getString(0) : null;
        }
    }

    @Override public synchronized void setSummaries(java.util.Map<String, String> summaries) {
        DatabaseIface d = open();
        d.beginTransaction();
        StatementIface s = null;
        try {
            s = d.compileStatement("UPDATE cards SET summary = ? WHERE uid = ?");
            for (java.util.Map.Entry<String, String> e : summaries.entrySet()) {
                s.clearBindings();
                s.bind(1, e.getValue());
                s.bind(2, e.getKey());
                s.execute();
            }
            d.setTransactionSuccessful();
        } finally {
            if (s != null) s.close();
            d.endTransaction();
        }
    }

    @Override public synchronized void put(Row row) {
        List<Row> one = new ArrayList<>();
        one.add(row);
        putAll(one);
    }

    @Override public synchronized void putAll(List<Row> rows) {
        DatabaseIface d = open();
        d.beginTransaction();
        StatementIface s = null;
        try {
            s = d.compileStatement("INSERT OR REPLACE INTO cards (uid, kind, event, updated, summary) VALUES (?, ?, ?, ?, ?)");
            for (Row r : rows) {
                s.clearBindings();
                s.bind(1, r.uid);
                s.bind(2, r.kind.name());
                s.bind(3, r.event);
                s.bind(4, r.updated);
                if (r.summary == null) s.bindNull(5); else s.bind(5, r.summary);
                s.execute();
            }
            d.setTransactionSuccessful();
        } finally {
            if (s != null) s.close();
            d.endTransaction();
        }
    }

    @Override public synchronized void remove(String uid) {
        open().execute("DELETE FROM cards WHERE uid = ?", new String[] { uid });
    }

    /** Removes the cards with these uids in one transaction. */
    synchronized void removeAll(java.util.Collection<String> uids) {
        DatabaseIface d = open();
        d.beginTransaction();
        StatementIface s = null;
        try {
            s = d.compileStatement("DELETE FROM cards WHERE uid = ?");
            for (String uid : uids) {
                s.clearBindings();
                s.bind(1, uid);
                s.execute();
            }
            d.setTransactionSuccessful();
        } finally {
            if (s != null) s.close();
            d.endTransaction();
        }
    }

    // ------------------------------------------------------------------ drafts: edits not saved yet

    /** Every draft that can be read; one that cannot is left where it is. */
    List<Draft> drafts() { return drafts(new java.util.HashMap<>()); }

    /** As {@link #drafts()}; puts the text of each that cannot be read into {@code unreadable}, by uid. */
    synchronized List<Draft> drafts(java.util.Map<String, String> unreadable) {
        List<Draft> out = new ArrayList<>();
        try (CursorIface c = open().query("SELECT uid, base, form, picks, is_new, created, updated FROM drafts", null)) {
            while (c.moveToNext()) {
                try {
                    Draft d = new Draft(c.getString(0), c.getString(1), c.getString(2), Draft.decode(c.getString(3)),
                            c.getLong(4) != 0, c.getLong(5), c.getLong(6));
                    d.shown();
                    out.add(d);
                } catch (RuntimeException e) {
                    com.atakmap.coremap.log.Log.e("CasualtyKit", "could not read the draft of " + c.getString(0), e);
                    unreadable.put(c.getString(0), c.getString(1) + " " + c.getString(2));
                }
            }
        }
        return out;
    }

    synchronized void putDraft(Draft d) {
        StatementIface s = open().compileStatement(
                "INSERT OR REPLACE INTO drafts (uid, base, form, picks, is_new, created, updated) VALUES (?, ?, ?, ?, ?, ?, ?)");
        try {
            s.bind(1, d.uid);
            s.bind(2, d.base);
            s.bind(3, d.form);
            s.bind(4, Draft.encode(d.picks));
            s.bind(5, d.isNew ? 1L : 0L);
            s.bind(6, d.created);
            s.bind(7, d.updated);
            s.execute();
        } finally {
            s.close();
        }
    }

    synchronized void removeDraft(String uid) { open().execute("DELETE FROM drafts WHERE uid = ?", new String[] { uid }); }

    synchronized void removeDrafts() { open().execute("DELETE FROM drafts", null); }

    @Override public synchronized String meta(String key) {
        try (CursorIface c = open().query("SELECT value FROM meta WHERE key = ?", new String[] { key })) {
            return c.moveToNext() ? c.getString(0) : null;
        }
    }

    @Override public synchronized void setMeta(String key, String value) {
        open().execute("INSERT OR REPLACE INTO meta (key, value) VALUES (?, ?)", new String[] { key, value });
    }

    @Override public synchronized void removeAll() {
        DatabaseIface d = open();
        d.beginTransaction();
        try {
            d.execute("DELETE FROM cards", null);
            d.execute("DELETE FROM meta", null);
            d.execute("DELETE FROM drafts", null);
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
    }
}
