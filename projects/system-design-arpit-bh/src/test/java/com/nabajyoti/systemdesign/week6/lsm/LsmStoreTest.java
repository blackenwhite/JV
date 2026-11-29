package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
}
