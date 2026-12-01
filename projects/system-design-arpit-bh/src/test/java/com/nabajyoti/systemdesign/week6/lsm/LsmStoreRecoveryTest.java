package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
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
    void openOrdersRunsByNumericIdNotNameOrMtime() throws Exception {
        writeRun(1, 1, 1);
        writeRun(2, 1, 2);
        writeRun(10, 1, 10);
        Files.setLastModifiedTime(
                directory.resolve("run-1.sst"),
                FileTime.from(Instant.now().plusSeconds(3600)));

        try (LsmStore store = LsmStore.open(directory)) {
            assertEquals(Optional.of(10), store.get(1));
            assertEquals(10, store.range(1, 2).get(1));
        }
    }

    @Test
    void nextFlushUsesMaxIdPlusOne() throws Exception {
        writeRun(10, 1, 10);

        try (LsmStore store = LsmStore.open(directory)) {
            store.put(2, 20);
            store.flush();
            assertTrue(Files.exists(directory.resolve("run-11.sst")));
            assertFalse(Files.exists(directory.resolve("run-1.sst")));
        }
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

        Path firstRun = directory.resolve("run-1.sst");
        byte[] afterCrash = Files.readAllBytes(firstRun);

        store.put(2, 20);
        store.flush();

        assertArrayEquals(afterCrash, Files.readAllBytes(firstRun), "existing run must not change");
        assertTrue(Files.exists(directory.resolve("run-2.sst")), "next flush must create a new run");
        assertEquals(Optional.of(10), store.get(1));
        assertEquals(Optional.of(20), store.get(2));
        store.close();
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

    private void writeRun(long id, int key, int value) throws Exception {
        TreeMap<Integer, Entry> records = new TreeMap<>();
        records.put(key, new Entry.Value(value));
        SsTable.write(directory.resolve("run-" + id + ".sst"), records);
    }
}