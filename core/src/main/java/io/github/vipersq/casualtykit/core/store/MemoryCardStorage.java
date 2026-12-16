package io.github.vipersq.casualtykit.core.store;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@link CardStorage} held in memory only: for tests, and as the model the database follows. */
public final class MemoryCardStorage implements CardStorage {
    private final Map<String, Row> rows = new LinkedHashMap<>();
    private final Map<String, String> meta = new LinkedHashMap<>();
    /** When set, the next write fails, so tests can see that nothing was half written. */
    public boolean failNextWrite;

    @Override public synchronized List<Row> loadAll() { return new ArrayList<>(rows.values()); }

    @Override public synchronized void put(Row row) throws Exception {
        failIfAsked();
        rows.put(row.uid, row);
    }

    @Override public synchronized void putAll(List<Row> add) throws Exception {
        failIfAsked();
        for (Row r : add) rows.put(r.uid, r);
    }

    @Override public synchronized void remove(String uid) { rows.remove(uid); }
    @Override public synchronized String meta(String key) { return meta.get(key); }
    @Override public synchronized void setMeta(String key, String value) { meta.put(key, value); }
    @Override public synchronized void removeAll() { rows.clear(); meta.clear(); }

    private void failIfAsked() throws Exception {
        if (failNextWrite) { failNextWrite = false; throw new Exception("write failed"); }
    }
}
