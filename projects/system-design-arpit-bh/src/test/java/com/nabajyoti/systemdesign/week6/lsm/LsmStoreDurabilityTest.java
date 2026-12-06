package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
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

    @Test
    void failedWalAppendFailsOnlyItsCallAndItsGroupMatesSurvive() throws Exception {
        LsmStore store = LsmStore.open(directory);
        ExecutorService writers = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "lsm-append-failure-writer");
            thread.setDaemon(true);
            return thread;
        });
        boolean forceHeld = false;
        boolean forceReleased = false;
        try {
            // An earlier returned write gives the group something to be compared against.
            store.put(1, 10);

            store.holdNextWalForce();
            forceHeld = true;

            Future<Void> put2 = writers.submit(() -> { store.put(2, 20); return null; });
            awaitCondition(() -> store.callsWaitingForWalForce() == 1
                            && store.walForcesStarted() == 1,
                    "put(2, 20) must be the only waiter on the held force");

            store.failNextWalAppend();
            assertThrows(IOException.class, () -> store.put(3, 30),
                    "a failed append must fail only the call that made it");

            Future<Void> put4 = writers.submit(() -> { store.put(4, 40); return null; });
            awaitCondition(() -> store.callsWaitingForWalForce() == 2,
                    "put(2, 20) and put(4, 40) must share the held force");

            store.releaseWalForce();
            forceReleased = true;
            put2.get(10, TimeUnit.SECONDS);
            put4.get(10, TimeUnit.SECONDS);

            assertEquals(Optional.of(10), store.get(1), "the earlier put is still visible");
            assertEquals(Optional.of(20), store.get(2), "the group mate survives the failed append");
            assertTrue(store.get(3).isEmpty(), "the failed append is not visible");
            assertEquals(Optional.of(40), store.get(4), "the later group mate survives");

            store.put(5, 50);

            // Leave the first store open: close flushes the memtable into a run-*.sst.
            LsmStore reopened = LsmStore.open(directory);
            assertEquals(Optional.of(10), reopened.get(1), "the earlier put replays");
            assertEquals(Optional.of(20), reopened.get(2), "the surviving group member replays");
            assertTrue(reopened.get(3).isEmpty(), "the failed append must not replay");
            assertEquals(Optional.of(40), reopened.get(4), "the surviving group member replays");
            assertEquals(Optional.of(50), reopened.get(5), "the later returned write replays");
            // Neither store is closed before this check.
        } finally {
            if (forceHeld && !forceReleased) {
                store.releaseWalForce();
            }
            writers.shutdownNow();
        }
    }

    @Test
    void failedWalForceFailsEveryCallInItsGroupAndNothingIsVisible() throws Exception {
        LsmStore store = LsmStore.open(directory);
        ExecutorService writers = Executors.newFixedThreadPool(3, runnable -> {
            Thread thread = new Thread(runnable, "lsm-force-failure-writer");
            thread.setDaemon(true);
            return thread;
        });
        boolean forceHeld = false;
        boolean forceReleased = false;
        try {
            store.put(1, 10);

            store.holdNextWalForce();
            forceHeld = true;
            store.failNextWalForce();

            List<Callable<Void>> writes = List.of(
                    () -> { store.put(2, 20); return null; },
                    () -> { store.put(3, 30); return null; },
                    () -> { store.delete(1); return null; });
            List<Future<Void>> calls = new ArrayList<>();
            for (Callable<Void> write : writes) {
                calls.add(writers.submit(write));
            }

            awaitCondition(() -> store.callsWaitingForWalForce() == 3
                            && store.walForcesStarted() == 1,
                    "three overlapping writes must share one held WAL force");

            store.releaseWalForce();
            forceReleased = true;
            for (Future<Void> call : calls) {
                ExecutionException wrapped = assertThrows(ExecutionException.class,
                        () -> call.get(10, TimeUnit.SECONDS),
                        "every call in the failed group must fail");
                assertInstanceOf(IOException.class, wrapped.getCause(),
                        "the cause of the group failure must be IOException");
            }

            assertEquals(Optional.of(10), store.get(1), "no record from the failed group is applied");
            assertTrue(store.get(2).isEmpty(), "put(2, 20) from the failed group is not visible");
            assertTrue(store.get(3).isEmpty(), "put(3, 30) from the failed group is not visible");
            NavigableMap<Integer, Integer> onlyEarlier = new TreeMap<>();
            onlyEarlier.put(1, 10);
            assertEquals(onlyEarlier, store.range(1, 4),
                    "range(1, 4) shows only the earlier returned write");

            // A new key, not a retry of the failed group.
            store.put(9, 90);
            assertEquals(Optional.of(10), store.get(1), "the earlier write stays visible");
            assertTrue(store.get(2).isEmpty(), "the failed group stays hidden");
            assertTrue(store.get(3).isEmpty(), "the failed group stays hidden");
            assertEquals(Optional.of(90), store.get(9), "the new returned write is visible");

            // Leave the first store open: close flushes the memtable into a run-*.sst.
            LsmStore reopened = LsmStore.open(directory);
            assertEquals(Optional.of(10), reopened.get(1), "the earlier write replays");
            assertTrue(reopened.get(2).isEmpty(), "the failed group does not replay");
            assertTrue(reopened.get(3).isEmpty(), "the failed group does not replay");
            assertEquals(Optional.of(90), reopened.get(9), "the new write replays");

            // Retry the failed group on the reopened store; its force is not failed.
            reopened.put(2, 20);
            reopened.put(3, 30);
            reopened.delete(1);

            assertTrue(reopened.get(1).isEmpty(), "the retry's delete is visible");
            assertEquals(Optional.of(20), reopened.get(2), "the retried put is visible");
            assertEquals(Optional.of(30), reopened.get(3), "the retried put is visible");
            assertEquals(Optional.of(90), reopened.get(9), "the new write stays visible");

            // Open a third store to check the retried writes were forced and replay.
            LsmStore third = LsmStore.open(directory);
            assertTrue(third.get(1).isEmpty(), "the retry's delete replays");
            assertEquals(Optional.of(20), third.get(2), "the retried put replays");
            assertEquals(Optional.of(30), third.get(3), "the retried put replays");
            assertEquals(Optional.of(90), third.get(9), "the new write replays");
            // No store is closed before this check.
        } finally {
            if (forceHeld && !forceReleased) {
                store.releaseWalForce();
            }
            writers.shutdownNow();
        }
    }

    @Test
    void hundredOverlappingWritesShareOneForceAndApplyInLogOrder() throws Exception {
        LsmStore store = LsmStore.open(directory);
        ExecutorService writers = Executors.newFixedThreadPool(100, runnable -> {
            Thread thread = new Thread(runnable, "lsm-hundred-writer");
            thread.setDaemon(true);
            return thread;
        });
        boolean forceHeld = false;
        boolean forceReleased = false;
        try {
            store.holdNextWalForce();
            forceHeld = true;

            List<Callable<Void>> firstBatch = new ArrayList<>();
            for (int key = 1; key <= 97; key++) {
                int value = key;
                firstBatch.add(() -> { store.put(value, value); return null; });
            }
            firstBatch.add(() -> { store.put(99, 1); return null; });

            List<Future<Void>> calls = new ArrayList<>();
            for (Callable<Void> write : firstBatch) {
                calls.add(writers.submit(write));
            }

            awaitCondition(() -> store.callsWaitingForWalForce() == 98
                            && store.walForcesStarted() == 1,
                    "98 overlapping writes must share one held WAL force");

            calls.add(writers.submit(() -> { store.put(99, 2); return null; }));
            calls.add(writers.submit(() -> { store.delete(50); return null; }));

            awaitCondition(() -> store.callsWaitingForWalForce() == 100
                            && store.walForcesStarted() == 1,
                    "the later put(99, 2) and delete(50) must join the same held force");

            store.releaseWalForce();
            forceReleased = true;
            for (Future<Void> call : calls) {
                call.get(10, TimeUnit.SECONDS);
            }

            assertHundredWriteState(store);

            // Leave the first store open: close flushes the memtable into a run-*.sst.
            LsmStore reopened = LsmStore.open(directory);
            assertHundredWriteState(reopened);

            // Neither store is closed before this check.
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

    private static void assertHundredWriteState(LsmStore store) throws Exception {
        assertEquals(Optional.of(2), store.get(99),
                "the later append put(99, 2) wins over put(99, 1)");
        assertTrue(store.get(50).isEmpty(),
                "the delete appended after put(50, 50) wins");
        for (int key = 1; key <= 97; key++) {
            if (key == 50) {
                continue;
            }
            assertEquals(Optional.of(key), store.get(key),
                    "key " + key + " keeps its single put");
        }
        NavigableMap<Integer, Integer> expected = new TreeMap<>();
        for (int key = 1; key <= 97; key++) {
            if (key == 50) {
                continue;
            }
            expected.put(key, key);
        }
        expected.put(99, 2);
        assertEquals(expected, store.range(1, 100),
                "range(1, 100) agrees with the gets");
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
