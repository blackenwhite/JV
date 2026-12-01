package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class LsmStoreTest {

    @TempDir
    Path directory;

    // Checks that a value put into the store can be read back from the memtable.
    @Test
    void putThenGetReadsTheMemtable() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);

            assertEquals(Optional.of(10), store.get(1));
        }
    }

    // Checks that after a flush the value is still readable and is written to a run file with no leftover temp file.
    @Test
    void flushThenGetReadsTheRun() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();

            assertEquals(Optional.of(10), store.get(1));
            assertTrue(Files.exists(directory.resolve("run-1.sst")));
            assertFalse(Files.exists(directory.resolve("run-1.sst.tmp")));
        }
    }

    // Checks that a new put after a flush overrides the flushed value in the memtable.
    @Test
    void overwriteAfterFlushWinsFromTheMemtable() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();
            store.put(1, 20);

            assertEquals(Optional.of(20), store.get(1));
        }
    }

    // Checks that a delete in the memtable hides a value that already sits in a flushed run.
    @Test
    void deleteAfterFlushHidesTheOlderValue() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();
            store.delete(1);

            assertTrue(store.get(1).isEmpty());
        }
    }

    // Checks that when two runs hold the same key, the newer run's value is returned.
    @Test
    void newerRunWinsOverOlderRun() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();
            store.put(1, 20);
            store.flush();

            assertEquals(Optional.of(20), store.get(1));
        }
    }

    // Checks that a delete flushed into a newer run still hides the key in an older run.
    @Test
    void flushedTombstoneHidesTheOlderRun() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();
            store.delete(1);
            store.flush();

            assertTrue(store.get(1).isEmpty());
            assertTrue(Files.exists(directory.resolve("run-2.sst")));
        }
    }

    // Checks that flushing an empty memtable does not create a run file.
    @Test
    void emptyFlushWritesNoFile() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.flush();

            assertFalse(Files.exists(directory.resolve("run-1.sst")));
            assertTrue(store.get(1).isEmpty());
        }
    }

    // Checks that the smallest possible int key and value are stored and read back correctly after a flush.
    @Test
    void minValueSurvivesFlush() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(Integer.MIN_VALUE, Integer.MIN_VALUE);
            store.flush();

            assertEquals(Optional.of(Integer.MIN_VALUE), store.get(Integer.MIN_VALUE));
        }
    }

    @Test
    void rangeReadsTheMemtable() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.put(2, 20);
            store.put(3, 30);

            assertEquals(List.of(1, 2), List.copyOf(store.range(1, 3).keySet()));
            assertEquals(10, store.range(1, 3).get(1));
            assertEquals(20, store.range(1, 3).get(2));
        }
    }

    @Test
    void rangeMergesMemtableOverARun() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.put(2, 20);
            store.flush();
            store.put(2, 22);

            NavigableMap<Integer, Integer> range = store.range(1, 3);
            assertEquals(10, range.get(1));
            assertEquals(22, range.get(2));
        }
    }

    @Test
    void newerRunWinsInRange() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();
            store.put(1, 20);
            store.flush();

            assertEquals(20, store.range(1, 2).get(1));
        }
    }

    @Test
    void memtableTombstoneRemovesOlderValueFromRange() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.put(2, 20);
            store.flush();
            store.delete(1);

            NavigableMap<Integer, Integer> range = store.range(1, 3);
            assertEquals(List.of(2), List.copyOf(range.keySet()));
        }
    }

    @Test
    void newerRunTombstoneRemovesOlderValueFromRange() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.put(2, 20);
            store.flush();
            store.delete(1);
            store.flush();

            NavigableMap<Integer, Integer> range = store.range(1, 3);
            assertEquals(List.of(2), List.copyOf(range.keySet()));
        }
    }

    @Test
    void rangeIsEmptyWhenLoEqualsHi() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            assertTrue(store.range(1, 1).isEmpty());
        }
    }

    @Test
    void rangeThrowsWhenLoIsGreaterThanHi() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            assertThrows(IllegalArgumentException.class, () -> store.range(3, 1));
        }
    }

    @Test
    void getOnMemtableProbesNoRuns() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.get(1);

            assertEquals(0, store.lastGetRunsProbed());
            assertEquals(0, store.lastGetDiskReads());
        }
    }

    @Test
    void getAfterFlushProbesOneRunAndReadsDisk() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();
            store.get(1);

            assertEquals(1, store.lastGetRunsProbed());
            assertTrue(store.lastGetDiskReads() >= 1);
        }
    }

    @Test
    void getStopsProbingAfterANewerTombstone() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();
            store.delete(1);
            store.flush();
            store.get(1);

            assertEquals(1, store.lastGetRunsProbed());
        }
    }

    @Test
    void flushReportsRecordBytesPlusFooter() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.put(2, 20);
            store.flush();

            assertEquals(
                    2L * RecordFormat.RECORD_BYTES + RecordFormat.FOOTER_BYTES,
                    store.lastFlushBytesWritten());
        }
    }

    @Test
    void emptyFlushReportsZeroBytes() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.flush();
            assertEquals(0L, store.lastFlushBytesWritten());
        }
    }

    @Test
    void putTriggersFlushAtTheRecordLimit() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            for (int i = 0; i < LsmStore.MEMTABLE_RECORD_LIMIT - 1; i++) {
                store.put(i, i * 10);
            }
            assertFalse(Files.exists(directory.resolve("run-1.sst")));

            store.put(LsmStore.MEMTABLE_RECORD_LIMIT - 1, 9990);

            assertTrue(Files.exists(directory.resolve("run-1.sst")));
            assertEquals(Optional.of(9990), store.get(LsmStore.MEMTABLE_RECORD_LIMIT - 1));
        }
        try (LsmStore store = LsmStore.open(directory)) {
            assertEquals(Optional.of(0), store.get(0));
        }
    }

    @Test
    void deleteCountsTowardsTheFlushLimit() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            for (int i = 0; i < LsmStore.MEMTABLE_RECORD_LIMIT - 1; i++) {
                store.put(i, i);
            }

            store.delete(LsmStore.MEMTABLE_RECORD_LIMIT - 1);

            assertTrue(Files.exists(directory.resolve("run-1.sst")));
            assertTrue(store.get(LsmStore.MEMTABLE_RECORD_LIMIT - 1).isEmpty());
        }
    }

    @Test
    void overwritesDoNotTriggerAFlush() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            for (int i = 0; i < LsmStore.MEMTABLE_RECORD_LIMIT * 2; i++) {
                store.put(1, i);
            }

            assertFalse(Files.exists(directory.resolve("run-1.sst")));
        }
    }
}
