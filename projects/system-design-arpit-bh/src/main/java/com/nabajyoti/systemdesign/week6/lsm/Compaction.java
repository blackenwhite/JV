package com.nabajyoti.systemdesign.week6.lsm;

import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

public final class Compaction {

    public static final int SIZE_RATIO = 10;

    private Compaction() {
    }

    public static int recordCapacity(int level) {
        if (level < 1) {
            throw new IllegalArgumentException("level must be at least 1");
        }
        int capacity = LsmStore.MEMTABLE_RECORD_LIMIT;
        for (int i = 0; i < level; i++) {
            capacity = Math.multiplyExact(capacity, SIZE_RATIO);
        }
        return capacity;
    }

    public static NavigableMap<Integer, Entry> merge(
            NavigableMap<Integer, Entry> newer,
            NavigableMap<Integer, Entry> older,
            boolean dropTombstones) {
        TreeMap<Integer, Entry> merged = new TreeMap<>();
        merged.putAll(older);
        merged.putAll(newer);
        if (!dropTombstones) {
            return merged;
        }
        TreeMap<Integer, Entry> live = new TreeMap<>();
        for (Map.Entry<Integer, Entry> record : merged.entrySet()) {
            if (record.getValue() instanceof Entry.Value) {
                live.put(record.getKey(), record.getValue());
            }
        }
        return live;
    }
}
