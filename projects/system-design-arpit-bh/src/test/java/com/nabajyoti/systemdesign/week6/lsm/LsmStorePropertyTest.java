package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Optional;
import java.util.Random;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

class LsmStorePropertyTest {

    private static final long SEED = 2_026_1130L;
    private static final int[] KEYS = {
            Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE, 42, -7, 3
    };
    private static final int[] VALUES = {
            Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE, 99, 7
    };

    @TempDir
    Path directory;

    @Test
    void randomOpsMatchATreeMap() throws Exception {
        Random random = new Random(SEED);
        TreeMap<Integer, Integer> model = new TreeMap<>();
        LsmStore store = LsmStore.open(directory);
        try {
            store.put(1, 1);
            model.put(1, 1);
            store.put(1, 2);
            model.put(1, 2);
            assertGet(store, model, 1, "overwrite before flush");

            store.flush();
            store.put(1, 3);
            model.put(1, 3);
            assertGet(store, model, 1, "overwrite after flush");

            store.delete(1);
            model.remove(1);
            store.flush();
            assertGet(store, model, 1, "delete present then flush");

            store.delete(1);
            model.remove(1);
            store.flush();
            assertGet(store, model, 1, "delete absent then flush");

            store.put(Integer.MIN_VALUE, Integer.MIN_VALUE);
            model.put(Integer.MIN_VALUE, Integer.MIN_VALUE);
            store.put(-1, -1);
            model.put(-1, -1);
            store.put(0, 0);
            model.put(0, 0);
            store.put(Integer.MAX_VALUE, Integer.MAX_VALUE);
            model.put(Integer.MAX_VALUE, Integer.MAX_VALUE);
            assertRange(store, model, Integer.MIN_VALUE, Integer.MAX_VALUE, "edge bounds");
            assertRange(store, model, 1, 1, "lo == hi");
            assertRange(store, model, 3, 1, "lo > hi");

            store.close();
            store = LsmStore.open(directory);
            assertGet(store, model, Integer.MIN_VALUE, "reopen after forced ops");

            for (int i = 0; i < 300; i++) {
                String step = "op " + i;
                int op = random.nextInt(6);
                if (op == 0) {
                    int key = KEYS[random.nextInt(KEYS.length)];
                    int value = VALUES[random.nextInt(VALUES.length)];
                    store.put(key, value);
                    model.put(key, value);
                } else if (op == 1) {
                    int key = KEYS[random.nextInt(KEYS.length)];
                    store.delete(key);
                    model.remove(key);
                } else if (op == 2) {
                    assertGet(store, model, KEYS[random.nextInt(KEYS.length)], step);
                } else if (op == 3) {
                    int lo = KEYS[random.nextInt(KEYS.length)];
                    int hi = KEYS[random.nextInt(KEYS.length)];
                    assertRange(store, model, lo, hi, step);
                } else if (op == 4) {
                    store.flush();
                } else {
                    store.close();
                    store = LsmStore.open(directory);
                    assertGet(store, model, KEYS[random.nextInt(KEYS.length)], step + " after reopen");
                    assertRange(
                            store,
                            model,
                            KEYS[random.nextInt(KEYS.length)],
                            KEYS[random.nextInt(KEYS.length)],
                            step + " range after reopen");
                }
            }
        } finally {
            store.close();
        }
    }

    @Disabled("run manually - takes ~6s")
    @Test
    void randomOpsAcrossCompactionsMatchATreeMap(@TempDir Path dir) throws Exception {
        Random random = new Random(7);
        TreeMap<Integer, Integer> model = new TreeMap<>();
        int space = 600_000;
        LsmStore store = LsmStore.open(dir);
        for (int i = 1; i <= 300_000; i++) {
            int key = random.nextInt(space) - space / 2;
            int roll = random.nextInt(100);
            if (roll < 55) { int v = random.nextInt(); store.put(key, v); model.put(key, v); }
            else if (roll < 90) { store.delete(key); model.remove(key); }
            else { assertEquals(Optional.ofNullable(model.get(key)), store.get(key), "op " + i); }
            if (i % 100_000 == 0) { store.close(); store = LsmStore.open(dir); }
        }
        assertEquals(model, store.range(Integer.MIN_VALUE, Integer.MAX_VALUE));
        assertTrue(Manifest.read(dir).orElseThrow().bottomLevel() >= 3, "must reach level 3");
        store.close();
    }

    private static void assertGet(
            LsmStore store, TreeMap<Integer, Integer> model, int key, String step) throws Exception {
        assertEquals(Optional.ofNullable(model.get(key)), store.get(key), step + " get key=" + key);
    }

    private static void assertRange(
            LsmStore store, TreeMap<Integer, Integer> model, int lo, int hi, String step)
            throws Exception {
        if (lo > hi) {
            assertThrows(IllegalArgumentException.class, () -> store.range(lo, hi), step);
            assertThrows(IllegalArgumentException.class, () -> model.subMap(lo, hi), step);
            return;
        }
        assertEquals(model.subMap(lo, hi), store.range(lo, hi), step + " range [" + lo + ", " + hi + ")");
    }
}