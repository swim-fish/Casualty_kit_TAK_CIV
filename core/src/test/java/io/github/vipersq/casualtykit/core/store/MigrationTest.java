package io.github.vipersq.casualtykit.core.store;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;
import io.github.vipersq.casualtykit.core.crdt.CardCodec;
import io.github.vipersq.casualtykit.core.crdt.CardCot;

class MigrationTest {
    static final long T = 1_800_000_000_000L, STALE = 86_400_000L;

    static Casualty casualty(String uid) {
        Casualty c = new Casualty();
        c.uid = uid;
        c.name = "LIN";
        c.timeOfInjury = T;
        return c;
    }

    static String legacy(String uid) { return CotCodec.toCot(casualty(uid), T, STALE); }
    static String crdt(String uid) { return CardCot.toCot(CardBridge.fromLegacy(casualty(uid)), T, STALE); }
    static String newer(String uid) {
        String xml = crdt(uid);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(<" + CardCodec.DETAIL + "[^>]*\\sv=\")(\\d+)\"").matcher(xml);
        assertTrue(m.find());
        return xml.substring(0, m.start(2)) + (Integer.parseInt(m.group(2)) + 1) + xml.substring(m.end(2));
    }

    @Test void everyKindIsCopiedAsItCameAndReadBack() throws Exception {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("CASKIT-1.cot", crdt("CASKIT-1"));
        files.put("CASKIT-2.cot", legacy("CASKIT-2"));
        files.put("CASKIT-3.cot", newer("CASKIT-3"));
        Map<String, Long> mod = new HashMap<>();
        mod.put("CASKIT-2.cot", 42L);
        MemoryCardStorage db = new MemoryCardStorage();

        Migration.Result r = Migration.run(files, mod, "log", db);

        assertTrue(r.verified);
        assertEquals(3, r.copied.size());
        Map<String, CardStorage.Row> rows = new HashMap<>();
        for (CardStorage.Row row : db.loadAll()) rows.put(row.uid, row);
        assertEquals(CardStorage.Kind.CRDT, rows.get("CASKIT-1").kind);
        assertEquals(CardStorage.Kind.LEGACY, rows.get("CASKIT-2").kind);
        assertEquals(CardStorage.Kind.NEWER, rows.get("CASKIT-3").kind);
        for (Map.Entry<String, String> f : files.entrySet())
            assertEquals(f.getValue(), rows.get(f.getKey().replace(".cot", "")).event, "stored byte for byte");
        assertEquals(42L, rows.get("CASKIT-2").updated);
        assertEquals("log", db.meta(Migration.SEND_LOG));
        assertNotNull(db.meta(Migration.DONE));
    }

    @Test void filesWithoutACasualtyAreLeftOut() throws Exception {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("CASKIT-1.cot", crdt("CASKIT-1"));
        files.put("broken.cot", "<event");
        files.put("notes.txt", crdt("CASKIT-9"));
        MemoryCardStorage db = new MemoryCardStorage();

        Migration.Result r = Migration.run(files, new HashMap<String, Long>(), null, db);

        assertTrue(r.verified);
        assertEquals(1, db.loadAll().size());
        assertTrue(r.skipped.contains("broken.cot"));
        assertTrue(r.skipped.contains("notes.txt"));
    }

    @Test void aFailedWriteLeavesNothingAndIsNotMarkedDone() throws Exception {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("CASKIT-1.cot", crdt("CASKIT-1"));
        MemoryCardStorage db = new MemoryCardStorage();
        db.failNextWrite = true;

        assertThrows(Exception.class, () -> Migration.run(files, new HashMap<String, Long>(), null, db));

        assertTrue(db.loadAll().isEmpty());
        assertNull(db.meta(Migration.DONE));
    }

    @Test void aSecondRunChangesNothing() throws Exception {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("CASKIT-1.cot", crdt("CASKIT-1"));
        MemoryCardStorage db = new MemoryCardStorage();
        Migration.run(files, new HashMap<String, Long>(), null, db);
        db.remove("CASKIT-1");

        Migration.Result again = Migration.run(files, new HashMap<String, Long>(), null, db);

        assertTrue(again.verified);
        assertTrue(again.copied.isEmpty());
        assertTrue(db.loadAll().isEmpty(), "a card forgotten after the migration does not come back");
    }
}
