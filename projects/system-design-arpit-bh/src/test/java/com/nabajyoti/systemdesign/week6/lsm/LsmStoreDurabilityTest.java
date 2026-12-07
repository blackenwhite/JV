package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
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

    // Checks that a returned put and delete survive reopen without a flush.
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

    // Checks that a write crashed after WAL append but before force is absent after open.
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

    // Checks that overlapping put and delete calls share one WAL force.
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

    // Checks that reads during an in-flight group see only earlier values.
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

    // Checks that a failed WAL append fails only its call while group mates survive.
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

    // Checks that a failed WAL force fails every call in its group and leaves nothing visible.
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

    // Checks that a hundred overlapping writes share one force and apply in log order.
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

    // Checks that a returned write survives while its flush is not yet in the manifest.
    @Test
    void aReturnedWriteSurvivesWhileItsFlushIsNotYetInTheManifest() throws Exception {
        LsmStore store = LsmStore.open(directory);
        boolean flushHeld = false;
        boolean flushReleased = false;
        try {
            store.holdNextFlush();
            flushHeld = true;

            putBatch(store, 0, LsmStore.MEMTABLE_RECORD_LIMIT - 1);

            assertEquals(Optional.of(0), store.get(0),
                    "get(0) sees the returned write while its flush is held");
            assertEquals(Optional.of(LsmStore.MEMTABLE_RECORD_LIMIT - 1),
                    store.get(LsmStore.MEMTABLE_RECORD_LIMIT - 1),
                    "get(999) sees the returned write while its flush is held");

            putBatch(store, LsmStore.MEMTABLE_RECORD_LIMIT, LsmStore.MEMTABLE_RECORD_LIMIT);

            assertFalse(hasLevelOneRun(directory),
                    "no level 1 run is listed while the flush is held");

            LsmStore reopened = LsmStore.open(directory);
            assertEquals(Optional.of(0), reopened.get(0));
            assertEquals(Optional.of(999), reopened.get(999));
            assertEquals(Optional.of(1000), reopened.get(1000));
            // Leave both stores open: closing either would flush into a run.

            store.releaseFlush();
            flushReleased = true;
            awaitLevelOneRun(directory, "a level 1 run is listed once the flush is released");

            LsmStore third = LsmStore.open(directory);
            assertEquals(Optional.of(0), third.get(0));
            assertEquals(Optional.of(1000), third.get(1000),
                    "the write applied on the fresh memtable stays in the log "
                            + "after the frozen one is named");
        } finally {
            if (flushHeld && !flushReleased) {
                store.releaseFlush();
            }
        }
    }

    // Checks that close waits for the background flush, then flushes the active memtable.
    @Test
    void closeWaitsForTheBackgroundFlushThenFlushesTheActiveMemtable() throws Exception {
        LsmStore store = LsmStore.open(directory);
        ExecutorService closer = newPool("lsm-held-close");
        boolean flushHeld = false;
        boolean flushReleased = false;
        try {
            store.holdNextFlush();
            flushHeld = true;

            putBatch(store, 0, LsmStore.MEMTABLE_RECORD_LIMIT - 1);
            putBatch(store, LsmStore.MEMTABLE_RECORD_LIMIT, LsmStore.MEMTABLE_RECORD_LIMIT + 2);

            Future<Void> close = closer.submit(() -> {
                store.close();
                return null;
            });
            Thread.sleep(300);
            assertFalse(close.isDone(), "close must wait for the held background flush");

            store.releaseFlush();
            flushReleased = true;
            close.get(30, TimeUnit.SECONDS);

            try (LsmStore reopened = LsmStore.open(directory)) {
                for (int key = 0; key <= LsmStore.MEMTABLE_RECORD_LIMIT + 2; key++) {
                    assertEquals(Optional.of(key), reopened.get(key),
                            "key " + key + " survives close");
                }
            }
        } finally {
            if (flushHeld && !flushReleased) {
                store.releaseFlush();
            }
            closer.shutdownNow();
        }
    }

    // Checks that a failed flush keeps the returned write.
    @Test
    void aFailedFlushKeepsTheReturnedWrite() throws Exception {
        LsmStore store = LsmStore.open(directory);
        boolean flushReleased = false;
        try {
            store.failNextFlush();

            putBatch(store, 0, LsmStore.MEMTABLE_RECORD_LIMIT - 1);

            awaitCondition(() -> store.failedFlushes() >= 1,
                    "the first flush attempt must fail at least once");
            assertFalse(hasLevelOneRun(directory),
                    "a failed flush must not list a level 1 run");

            LsmStore reopened = LsmStore.open(directory);
            assertEquals(Optional.of(0), reopened.get(0));
            assertEquals(Optional.of(999), reopened.get(999));
            // Leave this store open: closing it would flush a run.

            store.releaseFlush();
            flushReleased = true;
            awaitLevelOneRun(directory, "the retried flush lists a level 1 run after release");

            LsmStore third = LsmStore.open(directory);
            assertEquals(Optional.of(0), third.get(0));
            assertEquals(Optional.of(999), third.get(999));
        } finally {
            if (!flushReleased) {
                store.releaseFlush();
            }
        }
    }

    // Checks that a put waits when the fresh memtable is full and the frozen one is still flushing.
    @Test
    void aPutWaitsWhenTheFreshMemtableIsFullAndTheFrozenOneIsStillFlushing() throws Exception {
        LsmStore store = LsmStore.open(directory);
        ExecutorService waiting = newPool("lsm-waiting-writer");
        boolean flushHeld = false;
        boolean flushReleased = false;
        try {
            store.holdNextFlush();
            flushHeld = true;

            putBatch(store, 0, LsmStore.MEMTABLE_RECORD_LIMIT - 1);
            putBatch(store, LsmStore.MEMTABLE_RECORD_LIMIT, LsmStore.MEMTABLE_RECORD_LIMIT * 2 - 1);

            Future<Void> put = waiting.submit(() -> {
                store.put(LsmStore.MEMTABLE_RECORD_LIMIT * 2, LsmStore.MEMTABLE_RECORD_LIMIT * 2);
                return null;
            });
            Thread.sleep(300);
            assertFalse(put.isDone(),
                    "the put must wait while the fresh memtable is full "
                            + "and the frozen one is still flushing");

            store.releaseFlush();
            flushReleased = true;
            put.get(30, TimeUnit.SECONDS);

            try (LsmStore reopened = LsmStore.open(directory)) {
                assertEquals(Optional.of(0), reopened.get(0));
                assertEquals(Optional.of(1999), reopened.get(1999));
                assertEquals(Optional.of(2000), reopened.get(2000));
            }
        } finally {
            if (flushHeld && !flushReleased) {
                store.releaseFlush();
            }
            waiting.shutdownNow();
        }
    }

    // Overlaps a flush with a held WAL force, then checks close and reopen; added to pin the shutdown hang and "wal prefix past the appended log" throw.
    @Test
    void closeFailsWhenFlushShortensWalDuringHeldForce() throws Exception {
        LsmStore store = LsmStore.open(directory);
        ExecutorService writers = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "lsm-held-force-writer");
            thread.setDaemon(true);
            return thread;
        });
        boolean flushHeld = false;
        boolean flushReleased = false;
        boolean forceHeld = false;
        boolean forceReleased = false;
        try {
            store.holdNextFlush();
            flushHeld = true;

            putBatch(store, 0, LsmStore.MEMTABLE_RECORD_LIMIT - 1);
            awaitCondition(() -> store.memtableSize() == 0,
                    "the background flusher must freeze the full memtable while its flush is held");

            long appendedBeforeShorten = walSize();

            store.holdNextWalForce();
            forceHeld = true;

            List<Callable<Void>> writes = List.of(
                    () -> { store.put(1000, 1000); return null; },
                    () -> { store.put(1001, 1001); return null; });
            List<Future<Void>> calls = new ArrayList<>();
            for (Callable<Void> write : writes) {
                calls.add(writers.submit(write));
            }
            awaitCondition(() -> store.callsWaitingForWalForce() == 2
                            && store.walForcesStarted() == 1,
                    "two writes must be parked in the held WAL force");

            store.releaseFlush();
            flushReleased = true;
            awaitCondition(() -> walSize() < appendedBeforeShorten,
                    "the flush must shorten the WAL while the force is still held");

            store.releaseWalForce();
            forceReleased = true;
            for (Future<Void> call : calls) {
                call.get(10, TimeUnit.SECONDS);
            }

            assertTimeoutPreemptively(Duration.ofSeconds(10), store::close,
                    "close must return after the overlapping flush and force");
            try (LsmStore reopened = LsmStore.open(directory)) {
                assertEquals(Optional.of(1000), reopened.get(1000),
                        "the returned put from the held force survives close and open");
                assertEquals(Optional.of(1001), reopened.get(1001),
                        "the returned put from the held force survives close and open");
                assertEquals(Optional.of(0), reopened.get(0),
                        "the earlier returned put survives close and open");
            }
        } finally {
            if (forceHeld && !forceReleased) {
                store.releaseWalForce();
            }
            if (flushHeld && !flushReleased) {
                store.releaseFlush();
            }
            writers.shutdownNow();
        }
    }

    // Checks that close returns after a flush that overlaps a held WAL force.
    @Test
    void closeSurvivesFlushDuringHeldForce() throws Exception {
        LsmStore store = LsmStore.open(directory);
        ExecutorService writers = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "lsm-held-force-writer");
            thread.setDaemon(true);
            return thread;
        });
        boolean flushHeld = false;
        boolean flushReleased = false;
        boolean forceHeld = false;
        boolean forceReleased = false;
        try {
            store.holdNextFlush();
            flushHeld = true;

            putBatch(store, 0, LsmStore.MEMTABLE_RECORD_LIMIT - 1);
            awaitCondition(() -> store.memtableSize() == 0,
                    "the background flusher must freeze the full memtable while its flush is held");

            awaitCondition(() -> Files.exists(directory.resolve("WAL.0")),
                    "freezing the memtable must seal the current WAL as WAL.0");

            store.holdNextWalForce();
            forceHeld = true;

            List<Callable<Void>> writes = List.of(
                    () -> { store.put(1000, 1000); return null; },
                    () -> { store.put(1001, 1001); return null; });
            List<Future<Void>> calls = new ArrayList<>();
            for (Callable<Void> write : writes) {
                calls.add(writers.submit(write));
            }
            awaitCondition(() -> store.callsWaitingForWalForce() == 2
                            && store.walForcesStarted() == 1,
                    "two writes must be parked in the held WAL force");

            store.releaseFlush();
            flushReleased = true;
            awaitCondition(() -> Files.notExists(directory.resolve("WAL.0")),
                    "the flush must publish before retiring the sealed WAL while the force is held");

            store.releaseWalForce();
            forceReleased = true;
            for (Future<Void> call : calls) {
                call.get(10, TimeUnit.SECONDS);
            }

            assertTimeoutPreemptively(Duration.ofSeconds(10), store::close,
                    "close must return after the overlapping flush and force");
            try (LsmStore reopened = LsmStore.open(directory)) {
                assertEquals(Optional.of(1000), reopened.get(1000),
                        "the returned put from the held force survives close and open");
                assertEquals(Optional.of(1001), reopened.get(1001),
                        "the returned put from the held force survives close and open");
                assertEquals(Optional.of(0), reopened.get(0),
                        "the earlier returned put survives close and open");
            }
        } finally {
            if (forceHeld && !forceReleased) {
                store.releaseWalForce();
            }
            if (flushHeld && !flushReleased) {
                store.releaseFlush();
            }
            writers.shutdownNow();
        }
    }

    // Returns the current WAL file size in bytes.
    private long walSize() {
        try {
            return Files.size(directory.resolve(CommitLog.FILE_NAME));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Creates a single-thread daemon executor with the given name.
    private static ExecutorService newPool(String name) {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    // Submits puts for every key from firstKey through lastKey and waits for them.
    private static void putBatch(LsmStore store, int firstKey, int lastKey) throws Exception {
        ExecutorService batch = newPool("lsm-durability-batch");
        try {
            List<Future<Void>> calls = new ArrayList<>();
            for (int key = firstKey; key <= lastKey; key++) {
                int value = key;
                calls.add(batch.submit(() -> {
                    store.put(value, value);
                    return null;
                }));
            }
            for (Future<Void> call : calls) {
                call.get(30, TimeUnit.SECONDS);
            }
        } finally {
            batch.shutdownNow();
        }
    }

    // Returns true when the manifest lists a level-1 run.
    private static boolean hasLevelOneRun(Path directory) {
        try {
            return Manifest.read(directory).orElseThrow().runIdAt(1).isPresent();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Waits until the manifest lists a level-1 run, or fails with the given message.
    private static void awaitLevelOneRun(Path directory, String message) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!hasLevelOneRun(directory)) {
            if (System.nanoTime() >= deadline) {
                throw new AssertionError(message);
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(message, e);
            }
        }
    }

    // Asserts the store matches the expected state after the hundred-write scenario.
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

    // Asserts the store shows the in-flight group's values after they apply.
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

    // Spins until the condition is true, or fails with the given message.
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
