package io.github.vipersq.casualtykit.atak;

import com.atakmap.coremap.io.IOProviderFactory;
import com.atakmap.database.CursorIface;
import com.atakmap.database.DatabaseIface;
import com.atakmap.database.StatementIface;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import io.github.vipersq.casualtykit.core.store.CardStorage;

/**
 * The cards of this device in one SQLite database, opened through ATAK's IO provider so that the
 * storage ATAK is set up with (for example encrypted) applies to it too. One row per card holds its
 * event exactly as it was written or received; see {@link CardStorage}.
 */
final class SqliteCardStorage implements CardStorage {
    /** Bumped when the tables change; {@link #open} creates or upgrades them. */
    private static final int VERSION = 1;

    private final File file;
    private DatabaseIface db;

    SqliteCardStorage(File file) { this.file = file; }

    File file() { return file; }

    private synchronized DatabaseIface open() {
        if (db != null) return db;
        db = IOProviderFactory.createDatabase(file);
        if (db.getVersion() < VERSION) {
            db.beginTransaction();
            try {
                db.execute("CREATE TABLE IF NOT EXISTS cards (uid TEXT PRIMARY KEY, kind TEXT NOT NULL, "
                        + "event TEXT NOT NULL, updated INTEGER NOT NULL)", null);
                db.execute("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT)", null);
                db.setVersion(VERSION);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
        return db;
    }

    synchronized void close() {
        if (db != null) { db.close(); db = null; }
    }

    @Override public synchronized List<Row> loadAll() {
        List<Row> out = new ArrayList<>();
        try (CursorIface c = open().query("SELECT uid, kind, event, updated FROM cards", null)) {
            while (c.moveToNext())
                out.add(new Row(c.getString(0), Kind.valueOf(c.getString(1)), c.getString(2), c.getLong(3)));
        }
        return out;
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
            s = d.compileStatement("INSERT OR REPLACE INTO cards (uid, kind, event, updated) VALUES (?, ?, ?, ?)");
            for (Row r : rows) {
                s.clearBindings();
                s.bind(1, r.uid);
                s.bind(2, r.kind.name());
                s.bind(3, r.event);
                s.bind(4, r.updated);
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
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
    }
}
