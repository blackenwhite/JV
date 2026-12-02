package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;

import java.util.NavigableMap;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompactionTest {

    @Test
    void recordCapacityGrowsBySizeRatioPerLevel() {
        assertEquals(10_000, Compaction.recordCapacity(1));
        assertEquals(100_000, Compaction.recordCapacity(2));
        assertEquals(1_000_000, Compaction.recordCapacity(3));
        assertThrows(IllegalArgumentException.class, () -> Compaction.recordCapacity(0));
    }

    @Test
    void mergeKeepsTheNewerValueForADuplicateKey() {
        NavigableMap<Integer, Entry> merged = Compaction.merge(
                map(1, new Entry.Value(20)),
                map(1, new Entry.Value(10)),
                false);

        assertEquals(new Entry.Value(20), merged.get(1));
    }

    @Test
    void mergeKeepsTombstonesWhenNotDropping() {
        NavigableMap<Integer, Entry> merged = Compaction.merge(
                map(1, new Entry.Tombstone()),
                map(1, new Entry.Value(10)),
                false);

        assertInstanceOf(Entry.Tombstone.class, merged.get(1));
    }

    @Test
    void mergeDropsTombstonesWhenMergingIntoTheBottomLevel() {
        NavigableMap<Integer, Entry> merged = Compaction.merge(
                map(1, new Entry.Tombstone()),
                map(1, new Entry.Value(10)),
                true);

        assertTrue(merged.isEmpty());
    }

    @Test
    void mergeKeepsANewerValueOverAnOlderTombstone() {
        NavigableMap<Integer, Entry> merged = Compaction.merge(
                map(1, new Entry.Value(20)),
                map(1, new Entry.Tombstone()),
                true);

        assertEquals(new Entry.Value(20), merged.get(1));
    }

    private static NavigableMap<Integer, Entry> map(int key, Entry entry) {
        TreeMap<Integer, Entry> records = new TreeMap<>();
        records.put(key, entry);
        return records;
    }
}
