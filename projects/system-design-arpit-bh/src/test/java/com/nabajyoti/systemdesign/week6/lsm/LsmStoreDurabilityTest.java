package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Optional;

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
}
