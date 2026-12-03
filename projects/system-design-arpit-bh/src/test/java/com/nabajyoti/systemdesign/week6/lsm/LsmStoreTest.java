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

    @Test
    void secondFlushReplacesTheLevelOneRun() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();
            store.put(2, 20);
            store.flush();

            assertEquals(1, store.runCount(), "L1 holds one run, not one run per flush");
            assertEquals(Optional.of(10), store.get(1));
            assertEquals(Optional.of(20), store.get(2));

            assertTrue(Files.exists(directory.resolve("run-2.sst")));
            assertFalse(Files.exists(directory.resolve("run-1.sst")), "superseded run is deleted");

            String manifest = Files.readString(directory.resolve("MANIFEST"));
            assertTrue(manifest.contains("1 2"), "MANIFEST must list level 1 run 2: " + manifest);
            assertFalse(manifest.contains("1 1"), "MANIFEST must not still list run 1: " + manifest);
        }
    }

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
    void aMissingKeyThatTheFilterRejectsProbesNoRun() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            for (int i = 0; i < 12_000; i++) {
                store.put(i, i * 10);
            }
            assertEquals(2, store.runCount(), "two runs on disk, so a skipped run is visible");

            int probed = 0;
            int reads = 0;
            for (int probe = 100_000; probe < 100_100; probe++) {
                assertTrue(store.get(probe).isEmpty());
                probed += store.lastGetRunsProbed();
                reads += store.lastGetDiskReads();
            }

            assertTrue(probed <= 8,
                    "200 filter checks at about 0.8% false positives should let a handful through, "
                            + "but one absent key opened " + probed + " runs");
            assertTrue(reads <= probed * RecordFormat.PAGE_RECORDS,
                    "only a probed run may read disk, reads " + reads + " over " + probed + " probes");
        }
    }

    @Test
    void aTombstoneRunIsProbedAndNotSkippedByTheFilter() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(0, 100);
            for (int i = 1; i <= 11_000; i++) {
                store.put(i, i);
            }
            assertEquals(Optional.of(100), store.get(0), "key 0 must sit in the level two run");

            store.delete(0);
            store.flush();

            assertTrue(store.get(0).isEmpty(), "the tombstone in level one hides the value in level two");
            assertEquals(1, store.lastGetRunsProbed(),
                    "the run holding the tombstone must be probed, not skipped by the filter");
            assertEquals(Optional.of(11_000), store.get(11_000));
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

    // One flush writes records plus footer, and that is the first bytesWritten total.
    @Test
    void bytesWrittenCountsTheFlushedRunFile() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.put(2, 20);
            store.flush();

            assertEquals(runFileBytes(2), store.bytesWritten());
        }
    }

    // A second flush rewrites level one, so bytesWritten is the sum of both writes, not the live file.
    @Test
    void bytesWrittenAccumulatesRewrittenLevelOneFlushes() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();
            store.put(2, 20);
            store.flush();

            assertEquals(runFileBytes(1) + runFileBytes(2), store.bytesWritten());
            assertEquals(runFileBytes(2), store.lastFlushBytesWritten());
            assertEquals(runFileBytes(2), Files.size(directory.resolve("run-2.sst")));
        }
    }

    // An empty flush must not zero or bump the counter.
    @Test
    void emptyFlushDoesNotChangeBytesWritten() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();
            long afterFlush = store.bytesWritten();

            store.flush();

            assertEquals(afterFlush, store.bytesWritten());
            assertEquals(0L, store.lastFlushBytesWritten());
        }
    }

    // Compaction rewrites the merged run, so bytesWritten is larger than the files left on disk.
    @Test
    void bytesWrittenIncludesCompactionAndExceedsLiveFileSize() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            for (int key = 0; key < 11_000; key++) {
                store.put(key, key);
            }

            long expected = 0;
            for (int flush = 1; flush <= 11; flush++) {
                expected += runFileBytes(flush * 1_000);
            }
            expected += runFileBytes(11_000);

            long live = 0;
            try (var files = Files.list(directory)) {
                for (Path path : files.toList()) {
                    if (path.getFileName().toString().matches("run-\\d+\\.sst")) {
                        live += Files.size(path);
                    }
                }
            }

            assertEquals(expected, store.bytesWritten());
            assertEquals(runFileBytes(11_000), live, "one live level-two run after the cascade");
            assertTrue(store.bytesWritten() > live,
                    "WA must count rewritten bytes, not the size left on disk");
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

    @Test
    void twelveThousandPutsLeaveOneRunAtLevelOneAndOneAtLevelTwo() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            for (int i = 0; i < 12_000; i++) {
                store.put(i, i * 2);
            }

            assertEquals(2, store.runCount(), "compaction keeps one run per level");

            Manifest manifest = Manifest.read(directory).orElseThrow();
            assertEquals(2, manifest.runIdByLevel().size(), "one run per level: " + manifest.format());
            assertEquals(2, manifest.bottomLevel());

            try (SsTable levelOne = openListedRun(manifest, 1)) {
                assertTrue(levelOne.recordCount() <= Compaction.recordCapacity(1),
                        "L1 stayed within its capacity, was " + levelOne.recordCount());
            }
            try (SsTable levelTwo = openListedRun(manifest, 2)) {
                assertTrue(levelTwo.recordCount() > Compaction.recordCapacity(1),
                        "L2 holds the overflow, was " + levelTwo.recordCount());
            }

            assertEquals(Optional.of(0), store.get(0));
            assertEquals(Optional.of(23_998), store.get(11_999));
            assertEquals(12_000, store.range(0, 12_000).size());
        }
    }

    @Test
    void compactionKeepsADeletedKeyDeleted() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(0, 100);
            for (int i = 1; i <= 11_000; i++) {
                store.put(i, i);
            }
            assertEquals(Optional.of(100), store.get(0), "key 0 must now sit in the compacted bottom run");

            store.delete(0);
            store.flush();

            assertTrue(store.get(0).isEmpty());
            assertFalse(store.range(0, 1).containsKey(0));
        }
    }

    @Test
    void aCompactedTombstoneSurvivesReopen() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(0, 100);
            for (int i = 1; i <= 11_000; i++) {
                store.put(i, i);
            }
            store.delete(0);
            store.flush();
        }

        try (LsmStore reopened = LsmStore.open(directory)) {
            assertTrue(reopened.get(0).isEmpty());
            assertFalse(reopened.range(0, 1).containsKey(0));
            assertEquals(Optional.of(11_000), reopened.get(11_000));
        }
    }

    @Test
    void aValueWrittenAfterCompactionWinsOverTheCompactedValue() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(0, 100);
            for (int i = 1; i <= 11_000; i++) {
                store.put(i, i);
            }
            store.put(0, 999);
            store.flush();

            assertEquals(Optional.of(999), store.get(0));
            assertEquals(999, store.range(0, 1).get(0));
        }
    }

    @Test
    void aSecondCascadeMergesIntoTheExistingLevelTwoRun() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            for (int i = 0; i < 12_000; i++) {
                store.put(i, i);
            }
            assertEquals(2, store.runCount());

            for (int i = 12_000; i < 22_000; i++) {
                store.put(i, i);
            }

            Manifest manifest = Manifest.read(directory).orElseThrow();
            assertEquals(1, store.runCount(), "L1 is empty after the second cascade");
            assertEquals(Optional.empty(), manifest.runIdAt(1));
            try (SsTable levelTwo = openListedRun(manifest, 2)) {
                assertEquals(22_000, levelTwo.recordCount(), "L2 merges both cascades, not just the newest");
            }
            assertEquals(Optional.of(0), store.get(0));
            assertEquals(Optional.of(21_999), store.get(21_999));
            assertEquals(22_000, store.range(0, 22_000).size());
        }
    }

    @Test
    void aCascadeLeavesOnlyTheRunFilesTheManifestLists() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            for (int i = 0; i < 11_000; i++) {
                store.put(i, i);
            }
            Manifest manifest = Manifest.read(directory).orElseThrow();
            List<String> listed = manifest.runIdByLevel().values().stream()
                    .map(id -> "run-" + id + ".sst")
                    .sorted()
                    .toList();

            List<String> onDisk;
            try (var files = Files.list(directory)) {
                onDisk = files.map(path -> path.getFileName().toString())
                        .filter(name -> name.matches("run-\\d+\\.sst"))
                        .sorted()
                        .toList();
            }

            assertEquals(1, listed.size(), "the cascade emptied L1 into L2: " + manifest.format());
            assertEquals(listed, onDisk, "the cascade deleted the run it superseded");
        }
    }

    @Test
    void everyListedRunStaysWithinItsLevelCapacity() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            for (int i = 0; i < 22_000; i++) {
                store.put(i, i);
            }
            Manifest manifest = Manifest.read(directory).orElseThrow();
            for (int level : manifest.runIdByLevel().keySet()) {
                try (SsTable run = openListedRun(manifest, level)) {
                    assertTrue(run.recordCount() <= Compaction.recordCapacity(level),
                            "level " + level + " holds " + run.recordCount());
                }
            }
            assertEquals(22_000, store.range(0, 22_000).size());
        }
    }

    // A tombstone merged into level two while level three is the bottom must stay,
    // otherwise the older value in level three comes back.
    @Test
    void aTombstoneMergingAboveTheBottomLevelKeepsHidingTheOlderValue() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            for (int key = 0; key < 110_000; key++) {
                store.put(key, key * 10);
            }
            Manifest afterIngest = Manifest.read(directory).orElseThrow();
            assertEquals(3, afterIngest.bottomLevel(),
                    "110,000 records must reach level three: " + afterIngest.format());

            store.delete(0);
            for (int key = 110_000; key < 121_000; key++) {
                store.put(key, key * 10);
            }

            Manifest manifest = Manifest.read(directory).orElseThrow();
            assertEquals(3, manifest.bottomLevel(), "level three is still the bottom");
            assertTrue(manifest.runIdAt(2).isPresent(),
                    "the tombstone must have landed in level two: " + manifest.format());

            try (SsTable levelTwo = openListedRun(manifest, 2);
                 SsTable levelThree = openListedRun(manifest, 3)) {
                Entry inLevelTwo = levelTwo.get(0).orElse(null);
                assertInstanceOf(Entry.Tombstone.class, inLevelTwo,
                        "merging above the bottom level must keep the tombstone, level two held " + inLevelTwo);
                assertEquals(new Entry.Value(0), levelThree.get(0).orElse(null),
                        "level three still holds the value the tombstone has to hide");
            }

            assertTrue(store.get(0).isEmpty(), "the tombstone in level two hides level three");
            assertFalse(store.range(0, 1).containsKey(0));
            assertEquals(Optional.of(1_100_000), store.get(110_000));
        }
    }

    private SsTable openListedRun(Manifest manifest, int level) throws Exception {
        long runId = manifest.runIdAt(level).orElseThrow();
        return SsTable.open(directory.resolve("run-" + runId + ".sst"));
    }

    private static long runFileBytes(int records) {
        return (long) records * RecordFormat.RECORD_BYTES + RecordFormat.FOOTER_BYTES;
    }
}
