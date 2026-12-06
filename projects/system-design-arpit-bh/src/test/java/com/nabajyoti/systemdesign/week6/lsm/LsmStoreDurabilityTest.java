package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

class LsmStoreDurabilityTest {

    @TempDir
    Path directory;

    @Test
    void returnedPutAndDeleteSurviveOpenWithoutFlush() throws Exception {
        LsmStore store = LsmStore.open(directory);
        store.put(1, 10);
        store.put(2, 20);
        store.delete(2);

        assertEquals(Optional.of(10), store.get(1), "the returned put is visible before the reopen");
        assertTrue(store.get(2).isEmpty(), "the returned delete is visible before the reopen");

        // A crash does not call close: close flushes, and the invariant is a reopen with no flush.
        try (LsmStore reopened = LsmStore.open(directory)) {
            assertEquals(Optional.of(10), reopened.get(1),
                    "a returned put must still be visible after open");
            assertTrue(reopened.get(2).isEmpty(),
                    "a returned delete must still hide the key after open");
        } finally {
            store.close();
        }
    }

    @Test
    void crashAfterWalAppendBeforeForceIsNotVisibleAfterOpen() throws Exception {
        LsmStore store = LsmStore.open(directory);
        store.put(1, 10);
        store.put(2, 20);
        store.delete(2);

        // The record is appended to the WAL, then the process dies before force returns.
        store.injectWalCrash(WalCrashPoint.AFTER_APPEND_BEFORE_FORCE);
        assertThrows(InjectedWalCrash.class, () -> store.put(3, 30),
                "the write must crash after its WAL append and before force");

        // Do not close the crashed store: close flushes the memtable into a run file.

        try (LsmStore reopened = LsmStore.open(directory)) {
            assertEquals(Optional.of(10), reopened.get(1),
                    "a returned put whose force finished must survive the open");
            assertTrue(reopened.get(2).isEmpty(),
                    "a returned delete whose force finished must survive the open");
            assertTrue(reopened.get(3).isEmpty(),
                    "a write that never finished force must not be replayed");
        }
    }

    @Test
    void overlappingPutAndDeleteShareOneWalForce() throws Exception {
        LsmStore store = LsmStore.open(directory);
        ExecutorService writers = Executors.newFixedThreadPool(4, runnable -> {
            Thread thread = new Thread(runnable, "lsm-writer");
            thread.setDaemon(true);
            return thread;
        });
        boolean forceHeld = false;
        boolean forceReleased = false;
        try {
            // This write returns after its own force, before the group below starts.
            store.put(9, 90);

            store.holdNextWalForce();
            forceHeld = true;

            List<Callable<Void>> writes = List.of(
                    () -> { store.put(1, 10); return null; },
                    () -> { store.put(2, 20); return null; },
                    () -> { store.put(3, 30); return null; },
                    () -> { store.delete(9); return null; });
            List<Future<Void>> calls = new ArrayList<>();
            for (Callable<Void> write : writes) {
                calls.add(writers.submit(write));
            }

            awaitCondition(() -> store.callsWaitingForWalForce() == 4,
                    "four overlapping writes never waited on one shared WAL force; "
                            + "each call may have started its own force");
            assertEquals(1, store.walForcesStarted(),
                    "four overlapping writes must share one WAL force");

            store.releaseWalForce();
            forceReleased = true;
            for (Future<Void> call : calls) {
                call.get(10, TimeUnit.SECONDS);
            }

            assertEquals(Optional.of(10), store.get(1),
                    "put(1, 10) is visible after its call returns");
            assertEquals(Optional.of(20), store.get(2),
                    "put(2, 20) is visible after its call returns");
            assertEquals(Optional.of(30), store.get(3),
                    "put(3, 30) is visible after its call returns");
            assertTrue(store.get(9).isEmpty(),
                    "delete(9) is visible after its call returns");

            // Leave the first store open: close flushes the memtable into run-*.sst.
            LsmStore reopened = LsmStore.open(directory);
            assertEquals(Optional.of(10), reopened.get(1),
                    "the shared force must be replayed on open");
            assertEquals(Optional.of(20), reopened.get(2),
                    "the shared force must be replayed on open");
            assertEquals(Optional.of(30), reopened.get(3),
                    "the shared force must be replayed on open");
            assertTrue(reopened.get(9).isEmpty(),
                    "the shared tombstone must be replayed on open");

            // Also leave reopened open: close would write the run-*.sst this assertion rules out.
            try (DirectoryStream<Path> runFiles = Files.newDirectoryStream(directory, "run-*.sst")) {
                assertFalse(runFiles.iterator().hasNext(),
                        "the directory must contain no run-*.sst when neither store was closed");
            }
        } finally {
            if (forceHeld && !forceReleased) {
                store.releaseWalForce();
            }
            writers.shutdownNow();
        }
    }

    @Test
    void readsDuringAnInFlightGroupSeeOnlyTheEarlierValues() throws Exception {
        LsmStore store = LsmStore.open(directory);
        ExecutorService writers = Executors.newFixedThreadPool(5, runnable -> {
            Thread thread = new Thread(runnable, "lsm-group-writer");
            thread.setDaemon(true);
            return thread;
        });
        ExecutorService reader = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "lsm-group-reader");
            thread.setDaemon(true);
            return thread;
        });
        boolean forceHeld = false;
        boolean forceReleased = false;
        try {
            // Keys 1 and 2 live only in a run after this flush.
            store.put(1, 10);
            store.put(2, 20);
            store.flush();

            // Keys 3 and 4 live only in the memtable while the group is in flight.
            store.put(3, 30);
            store.put(4, 40);

            store.holdNextWalForce();
            forceHeld = true;

            List<Callable<Void>> writes = List.of(
                    () -> { store.put(1, 11); return null; },
                    () -> { store.delete(2); return null; },
                    () -> { store.put(3, 33); return null; },
                    () -> { store.delete(4); return null; },
                    () -> { store.put(5, 50); return null; });
            List<Future<Void>> calls = new ArrayList<>();
            for (Callable<Void> write : writes) {
                calls.add(writers.submit(write));
            }

            awaitCondition(() -> store.callsWaitingForWalForce() == 5
                            && store.walForcesStarted() == 1,
                    "five overlapping writes must share one held WAL force");

            // This read runs on another thread and finishes before the force is released.
            Future<Void> read = reader.submit(() -> {
                assertEquals(Optional.of(10), store.get(1), "get(1) before the group applies");
                assertEquals(Optional.of(20), store.get(2), "get(2) before the group applies");
                assertEquals(Optional.of(30), store.get(3), "get(3) before the group applies");
                assertEquals(Optional.of(40), store.get(4), "get(4) before the group applies");
                assertTrue(store.get(5).isEmpty(), "get(5) before the group applies");
                NavigableMap<Integer, Integer> earlier = new TreeMap<>();
                earlier.put(1, 10);
                earlier.put(2, 20);
                earlier.put(3, 30);
                earlier.put(4, 40);
                assertEquals(earlier, store.range(1, 6), "range(1, 6) before the group applies");
                return null;
            });
            read.get(10, TimeUnit.SECONDS);

            store.releaseWalForce();
            forceReleased = true;
            for (Future<Void> call : calls) {
                call.get(10, TimeUnit.SECONDS);
            }

            assertGroupVisible(store);

            // Leave the first store open: close flushes the memtable into a run-*.sst.
            LsmStore reopened = LsmStore.open(directory);
            assertGroupVisible(reopened);
            // Neither store is closed before this check.
        } finally {
            if (forceHeld && !forceReleased) {
                store.releaseWalForce();
            }
            writers.shutdownNow();
            reader.shutdownNow();
        }
    }

    private static void assertGroupVisible(LsmStore store) throws Exception {
        assertEquals(Optional.of(11), store.get(1), "put(1, 11) is visible after the group");
        assertTrue(store.get(2).isEmpty(), "delete(2) is visible after the group");
        assertEquals(Optional.of(33), store.get(3), "put(3, 33) is visible after the group");
        assertTrue(store.get(4).isEmpty(), "delete(4) is visible after the group");
        assertEquals(Optional.of(50), store.get(5), "put(5, 50) is visible after the group");
        NavigableMap<Integer, Integer> live = new TreeMap<>();
        live.put(1, 11);
        live.put(3, 33);
        live.put(5, 50);
        assertEquals(live, store.range(1, 6), "range(1, 6) after the group");
    }

    private static void awaitCondition(BooleanSupplier condition, String message) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() >= deadline) {
                throw new AssertionError(message);
            }
            Thread.onSpinWait();
        }
    }
}
