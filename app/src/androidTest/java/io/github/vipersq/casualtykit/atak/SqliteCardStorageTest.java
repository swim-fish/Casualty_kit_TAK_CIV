package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.atakmap.coremap.io.IOProviderFactory;
import com.atakmap.database.CursorIface;
import com.atakmap.database.DatabaseIface;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.store.CardStorage.Kind;
import io.github.vipersq.casualtykit.core.store.CardStorage.Row;
import io.github.vipersq.casualtykit.core.store.Draft;

/** The card database on ATAK's own SQLite, in a folder of the test; the user's cards are not opened. */
@RunWith(InPlugin.class)
public class SqliteCardStorageTest {
    private File dir, file;

    /** ATAK brings the database library and the IO provider. */
    @BeforeClass public static void atak() throws Exception { InAtak.start(); }

    @Before public void folder() {
        dir = InAtak.emptyFolder("db");
        file = new File(dir, "cards.sqlite");
    }

    @After public void clean() { InAtak.delete(dir); }

    @Test public void aNewDatabaseGivesSpaceBackInSlices() {
        SqliteCardStorage s = new SqliteCardStorage(file);
        s.put(new Row("U1", Kind.CRDT, "<event/>", 5, "sum"));
        s.setMeta("k", "v");
        s.close();
        assertEquals(2, number("PRAGMA auto_vacuum"));
        assertEquals(3, number("PRAGMA user_version"));
        assertEquals(new TreeSet<>(Arrays.asList("cards", "drafts", "meta")), tables());

        s = new SqliteCardStorage(file);
        fill(s);
        long start = System.nanoTime();
        long[] size = s.compactIfWorth(new AtomicBoolean(true));
        long ms = (System.nanoTime() - start) / 1000000;
        // One page a slice took 53 s on an emulator, 256 pages a slice well under one second.
        assertTrue("took " + ms + " ms", ms < 15000);
        assertNotNull("12 MB of free pages are worth it", size);
        assertTrue(size[0] + " -> " + size[1], size[0] > 11 << 20 && size[1] < 1 << 20);
        assertNull("nothing left to give back", s.compactIfWorth(new AtomicBoolean(true)));
        assertEquals("[U1 CRDT <event/> 5 sum]", text(s.loadAll()));
        assertEquals("v", s.meta("k"));
        s.close();
        assertWhole();
    }

    @Test public void version1IsUpgradedAndShrunk() { upgraded(1); }

    @Test public void version2IsUpgradedAndShrunk() { upgraded(2); }

    private void upgraded(int version) {
        old(version);
        long before = file.length();
        assertEquals(0, number("PRAGMA auto_vacuum"));

        SqliteCardStorage s = new SqliteCardStorage(file);
        String rows = text(s.loadAll()), sum = version == 1 ? "null" : "sum";
        assertEquals("[CARD-A CRDT <event uid='A'/> 11 " + sum + ", CARD-B LEGACY <event>中文</event> 12 " + sum + "]", rows);
        assertEquals("yes", s.meta("migrated"));
        s.putDraft(draft("CARD-A", 1));

        assertNull("stopped before it began", s.compactIfWorth(new AtomicBoolean(false)));
        long[] size = s.compactIfWorth(new AtomicBoolean(true));
        assertNotNull(size);
        assertTrue(size[0] + " -> " + size[1], size[0] > 11 << 20 && size[1] < 1 << 20);
        assertEquals(rows, text(s.loadAll()));
        assertEquals("yes", s.meta("migrated"));
        assertEquals(1, s.drafts().size());
        s.close();

        assertEquals("later runs go in slices", 2, number("PRAGMA auto_vacuum"));
        assertEquals(3, number("PRAGMA user_version"));
        assertTrue(before + " -> " + file.length(), file.length() < 1 << 20);
        assertWhole();
    }

    @Test public void manyThreadsNeitherBlockNorLeaveCursorsOpen() throws Exception {
        final SqliteCardStorage s = new SqliteCardStorage(file);
        final int rounds = 60;
        List<Callable<Void>> work = new ArrayList<>();
        for (int t = 0; t < 2; t++) {
            final int n = t;
            work.add(() -> { for (int i = 0; i < rounds; i++) s.putAll(rows("T" + n + "-", 20, i)); return null; });
        }
        work.add(() -> {
            for (int i = 0; i < rounds; i++) {
                TreeMap<String, String> sums = new TreeMap<>();
                for (int k = 0; k < 20; k++) sums.put("T0-" + k, "sum " + i);
                s.setSummaries(sums);
            }
            return null;
        });
        work.add(() -> { for (int i = 0; i < rounds; i++) { s.putDraft(draft("DRAFT-" + i % 5, i)); s.removeDraft("DRAFT-" + (i + 2) % 5); } return null; });
        work.add(() -> { for (int i = 0; i < rounds; i++) { s.loadAll(); s.loadForStart("x"); s.event("T1-3"); s.drafts(); s.meta("k"); } return null; });
        work.add(() -> { for (int i = 0; i < rounds; i++) { s.setMeta("k", "" + i); s.compactIfWorth(new AtomicBoolean(true)); } return null; });
        work.add(() -> { for (int i = 0; i < rounds / 10; i++) { s.removeAll(); Thread.sleep(20); } return null; });

        ExecutorService pool = Executors.newFixedThreadPool(work.size());
        try {
            for (Future<Void> f : pool.invokeAll(work, 90, TimeUnit.SECONDS)) f.get(); // throws when cancelled or failed
        } finally {
            pool.shutdownNow();
        }
        s.removeAll();
        s.putAll(rows("Z", 3, 1));
        assertEquals(3, s.loadAll().size());
        assertTrue("the test sees the open file", opened() > 0);
        s.close();
        // SQLite keeps the file open for as long as a cursor or statement on it was not closed.
        assertEquals("still open after close()", 0, opened());
        assertWhole();
    }

    // ------------------------------------------------------------------ helpers

    private static List<Row> rows(String prefix, int n, long updated) {
        List<Row> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new Row(prefix + i, Kind.CRDT, "<event n='" + updated + "'/>", updated));
        return out;
    }

    private static Draft draft(String uid, long updated) {
        Casualty c = new Casualty();
        c.uid = uid;
        c.name = "TEST";
        return new Draft(uid, "", Draft.textOf(c), Collections.singletonMap("name", "TEST"), true, 1, updated);
    }

    /** Leaves some 12 MB of free pages behind. */
    private static void fill(SqliteCardStorage s) {
        List<Row> junk = new ArrayList<>();
        List<String> uids = new ArrayList<>();
        for (int i = 0; i < 120; i++) { junk.add(new Row("J" + i, Kind.CRDT, big(), 1)); uids.add("J" + i); }
        s.putAll(junk);
        s.removeAll(uids);
    }

    private static String big() {
        char[] c = new char[100 * 1024];
        Arrays.fill(c, 'x');
        return new String(c);
    }

    /** A database as version 0.7.1 (1) or an unreleased build (2) left it, with 12 MB of free pages. */
    private void old(int version) {
        DatabaseIface db = IOProviderFactory.createDatabase(file);
        try {
            String more = version == 1 ? "" : ", summary TEXT", value = version == 1 ? "" : ", 'sum'";
            db.execute("CREATE TABLE cards (uid TEXT PRIMARY KEY, kind TEXT NOT NULL, event TEXT NOT NULL, updated INTEGER NOT NULL" + more + ")", null);
            db.execute("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT)", null);
            db.execute("INSERT INTO meta VALUES ('migrated', 'yes')", null);
            db.execute("INSERT INTO cards VALUES ('CARD-A', 'CRDT', '<event uid=''A''/>', 11" + value + ")", null);
            db.execute("INSERT INTO cards VALUES ('CARD-B', 'LEGACY', '<event>中文</event>', 12" + value + ")", null);
            db.beginTransaction();
            for (int i = 0; i < 120; i++)
                db.execute("INSERT INTO cards (uid, kind, event, updated) VALUES (?, 'CRDT', ?, 1)", new String[] { "J" + i, big() });
            db.setTransactionSuccessful();
            db.endTransaction();
            db.execute("DELETE FROM cards WHERE uid LIKE 'J%'", null);
            db.setVersion(version);
        } finally {
            db.close();
        }
    }

    private static String text(List<Row> rows) {
        TreeSet<String> out = new TreeSet<>();
        for (Row r : rows) out.add(r.uid + " " + r.kind + " " + r.event + " " + r.updated + " " + r.summary);
        return out.toString();
    }

    private String first(String sql) {
        DatabaseIface db = IOProviderFactory.createDatabase(file);
        try (CursorIface c = db.query(sql, null)) {
            return c.moveToNext() ? c.getString(0) : null;
        } finally {
            db.close();
        }
    }

    private long number(String sql) { return Long.parseLong(first(sql)); }

    private void assertWhole() { assertEquals("ok", first("PRAGMA integrity_check")); }

    private TreeSet<String> tables() {
        return new TreeSet<>(Arrays.asList(first("SELECT group_concat(name) FROM sqlite_master WHERE type = 'table'").split(",")));
    }

    /** How often this process has the database file open. */
    private int opened() throws Exception {
        int n = 0;
        File[] fds = new File("/proc/self/fd").listFiles();
        assertNotNull(fds);
        for (File f : fds) {
            try {
                if (android.system.Os.readlink(f.getPath()).endsWith(file.getParentFile().getName() + "/" + file.getName())) n++;
            } catch (android.system.ErrnoException closedMeanwhile) {
                // Not one of ours: the database is not used by another thread here.
            }
        }
        return n;
    }
}
