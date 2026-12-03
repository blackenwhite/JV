package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

class LsmStoreRecoveryTest {

    @TempDir
    Path directory;

    @Test
    void closeFlushesAndReopenReadsTheValue() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
        }

        try (LsmStore store = LsmStore.open(directory)) {
            assertEquals(Optional.of(10), store.get(1));
        }
    }

    @Test
    void openDeletesStrayTmpFiles() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();
        }
        Path tmp = directory.resolve("run-2.sst.tmp");
        Files.write(tmp, new byte[] {1, 2, 3});

        try (LsmStore store = LsmStore.open(directory)) {
            assertEquals(Optional.of(10), store.get(1));
        }
        assertFalse(Files.exists(tmp));
    }

    @Test
    void openDeletesUnlistedRunFile() throws Exception {
        TreeMap<Integer, Entry> records = new TreeMap<>();
        records.put(99, new Entry.Value(990));
        SsTable.write(directory.resolve("run-99.sst"), records);

        try (LsmStore store = LsmStore.open(directory)) {
            assertEquals(Optional.empty(), store.get(99));
        }
        assertFalse(Files.exists(directory.resolve("run-99.sst")));
    }

    @Test
    void putAfterCloseThrows() throws Exception {
        LsmStore store = LsmStore.open(directory);
        store.close();

        assertThrows(IllegalStateException.class, () -> store.put(1, 10));
    }

    @Test
    void crashAfterWriteTmpReopensAsOldState() throws Exception {
        assertReopenAfterCrash(FlushCrashPoint.AFTER_WRITE_TMP, false);
    }

    @Test
    void crashAfterFsyncReopensAsOldState() throws Exception {
        assertReopenAfterCrash(FlushCrashPoint.AFTER_FSYNC, false);
    }

    @Test
    void crashAfterRenameReopensAsNewState() throws Exception {
        assertReopenAfterCrash(FlushCrashPoint.AFTER_RENAME, true);
    }

    @Test
    void crashAfterAddRunReopensAsNewState() throws Exception {
        assertReopenAfterCrash(FlushCrashPoint.AFTER_ADD_RUN, true);
    }

    @Test
    void crashAfterRunRenamedReopensAsOldState() throws Exception {
        assertReopenAfterCrash(FlushCrashPoint.AFTER_RUN_RENAME, false);
    }

    @Test
    void crashDoesNotChangeAnExistingRun() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();
        }
        Path older = directory.resolve("run-1.sst");
        byte[] before = Files.readAllBytes(older);

        LsmStore store = LsmStore.open(directory);
        store.put(1, 11);
        assertThrows(InjectedFlushCrash.class, () -> store.flush(FlushCrashPoint.AFTER_WRITE_TMP));

        assertArrayEquals(before, Files.readAllBytes(older));
    }

    @Test
    void flushAfterCrashDoesNotReuseTheCrashedFlushId() throws Exception {
        LsmStore store = LsmStore.open(directory);
        store.put(1, 10);
        assertThrows(InjectedFlushCrash.class, () -> store.flush(FlushCrashPoint.AFTER_RENAME));

        store.put(2, 20);
        store.flush();

        assertTrue(Files.exists(directory.resolve("run-2.sst")), "next flush must create a new run");
        assertFalse(Files.exists(directory.resolve("run-1.sst.tmp")), "no temp file is left behind");
        assertEquals(Optional.of(10), store.get(1));
        assertEquals(Optional.of(20), store.get(2));
        store.close();

        try (LsmStore reopened = LsmStore.open(directory)) {
            assertEquals(Optional.of(10), reopened.get(1));
            assertEquals(Optional.of(20), reopened.get(2));
            assertEquals(1, reopened.runCount());
        }
    }

    // A crash while compacting level one into level two must leave the level one run intact.
    @Test
    void compactionCrashAfterWriteTmpReopensAsTheOldState() throws Exception {
        assertCompactionCrashKeepsTheOldState(CompactionCrashPoint.AFTER_WRITE_TMP);
    }

    // A crash after the new run file is fsynced still leaves the old manifest as the truth.
    @Test
    void compactionCrashAfterFsyncReopensAsTheOldState() throws Exception {
        assertCompactionCrashKeepsTheOldState(CompactionCrashPoint.AFTER_FSYNC);
    }

    // A renamed run file that the manifest does not list yet is garbage, not data.
    @Test
    void compactionCrashAfterRenameReopensAsTheOldState() throws Exception {
        assertCompactionCrashKeepsTheOldState(CompactionCrashPoint.AFTER_RENAME);
    }

    // A written MANIFEST.tmp is not read on open, so the old manifest still wins.
    @Test
    void compactionCrashAfterManifestTmpReopensAsTheOldState() throws Exception {
        assertCompactionCrashKeepsTheOldState(CompactionCrashPoint.AFTER_WRITE_MANIFEST_TMP);
    }

    // An fsynced MANIFEST.tmp that was never renamed is still not the live manifest.
    @Test
    void compactionCrashAfterManifestFsyncReopensAsTheOldState() throws Exception {
        assertCompactionCrashKeepsTheOldState(CompactionCrashPoint.AFTER_MANIFEST_FSYNC);
    }

    // Once the new manifest is live, a crash before any delete must still reopen as the merged state.
    @Test
    void compactionCrashAfterManifestRenameReopensAsTheNewState() throws Exception {
        assertCompactionCrashKeepsTheNewState(
                CompactionCrashPoint.AFTER_MANIFEST_RENAME, 10_998, 10_999);
    }

    // One of the two superseded files deleted, the other still on disk: reopen finishes the job.
    @Test
    void compactionCrashAfterDeletingOneOldRunReopensAsTheNewState() throws Exception {
        assertCompactionCrashKeepsTheNewState(
                CompactionCrashPoint.AFTER_PARTIAL_DELETE_OLD, 21_998, 21_999);
    }

    private void assertCompactionCrashKeepsTheNewState(
            CompactionCrashPoint point, int prePuts, int lastKey) throws Exception {
        LsmStore store = LsmStore.open(directory);
        for (int key = 0; key < prePuts; key++) {
            store.put(key, key);
        }
        store.injectCompactionCrash(point);

        assertThrows(InjectedCompactionCrash.class, () -> {
            store.put(prePuts, prePuts);
            store.put(lastKey, lastKey);
        });

        try (LsmStore reopened = LsmStore.open(directory)) {
            assertEquals(1, reopened.runCount(), "the merged run is the only run after the crash");
            assertEquals(Optional.of(0), reopened.get(0));
            assertEquals(Optional.of(lastKey), reopened.get(lastKey));
            assertEquals(lastKey + 1, reopened.range(0, lastKey + 1).size());
            assertEquals(1, runFilesOnDisk(),
                    "reopen deletes the superseded run files the manifest no longer lists");
        }
    }

    private int runFilesOnDisk() throws Exception {
        try (var files = Files.list(directory)) {
            return (int) files
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.matches("run-\\d+\\.sst"))
                    .count();
        }
    }

    private SsTable openListedRun(Manifest manifest, int level) throws Exception {
        long runId = manifest.runIdAt(level).orElseThrow();
        return SsTable.open(directory.resolve("run-" + runId + ".sst"));
    }

    private void assertCompactionCrashKeepsTheOldState(CompactionCrashPoint point) throws Exception {
        LsmStore store = LsmStore.open(directory);
        for (int key = 0; key < 10_998; key++) {
            store.put(key, key);
        }
        store.injectCompactionCrash(point);

        assertThrows(InjectedCompactionCrash.class, () -> {
            for (int key = 10_998; key < 11_000; key++) {
                store.put(key, key);
            }
        });

        try (LsmStore reopened = LsmStore.open(directory)) {
            assertEquals(1, reopened.runCount(), "the level one run must survive the crashed merge");

            Manifest manifest = Manifest.read(directory).orElseThrow();
            assertTrue(manifest.runIdAt(1).isPresent(),
                    "pre-compaction state keeps the merged run at level one: " + manifest.format());
            assertTrue(manifest.runIdAt(2).isEmpty(),
                    "pre-compaction state must not list a level two run: " + manifest.format());
            try (SsTable levelOne = openListedRun(manifest, 1)) {
                assertEquals(11_000, levelOne.recordCount(), "the whole flush landed in the level one run");
            }

            assertEquals(Optional.of(0), reopened.get(0));
            assertEquals(Optional.of(10_999), reopened.get(10_999));
            assertEquals(11_000, reopened.range(0, 11_000).size());
            assertEquals(1, runFilesOnDisk(),
                    "reopen deletes the compaction output the old manifest does not list");
        }
    }

    private void assertReopenAfterCrash(FlushCrashPoint point, boolean flushCompleted) throws Exception {
        TreeMap<Integer, Integer> before = new TreeMap<>();
        before.put(1, 10);
        before.put(2, 20);
        LsmStore store = LsmStore.open(directory);
        store.put(1, 10);
        store.put(2, 20);
        store.flush();
        store.put(1, 11);
        store.delete(2);
        TreeMap<Integer, Integer> after = new TreeMap<>();
        after.put(1, 11);

        assertThrows(InjectedFlushCrash.class, () -> store.flush(point));
        assertTrue(matches(store, before) || matches(store, after));

        try (LsmStore reopened = LsmStore.open(directory)) {
            if (flushCompleted) {
                assertTrue(matches(reopened, after));
            } else {
                assertTrue(matches(reopened, before));
            }
        }
    }

    private static boolean matches(LsmStore store, TreeMap<Integer, Integer> model) throws Exception {
        for (int key : new int[] {1, 2, 3}) {
            if (!java.util.Objects.equals(Optional.ofNullable(model.get(key)), store.get(key))) {
                return false;
            }
        }
        return model.subMap(1, 3).equals(store.range(1, 3));
    }

    @Test
    void flushPersistsManifestListingTheRun() throws Exception {
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(1, 10);
            store.flush();

            Path manifest = directory.resolve("MANIFEST");
            assertTrue(Files.exists(manifest), "MANIFEST must exist after flush");
            String text = Files.readString(manifest);
            assertTrue(text.contains("nextRunId 2"), "MANIFEST must advance nextRunId: " + text);
            assertTrue(text.contains("1 1"), "MANIFEST must list level 1 run 1: " + text);

            assertEquals(Optional.of(10), store.get(1));
        }
    }
}