package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Random;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemtableTest {

    // Checks that a value written with put can be read back with get.
    @Test
    void putThenGetReturnsTheValue() {
        Memtable memtable = new Memtable();
        memtable.put(1, 10);

        assertEquals(Optional.of(10), memtable.get(1));
    }

    // Checks that get returns empty for a key that was never written.
    @Test
    void getIsEmptyWhenTheKeyWasNeverWritten() {
        Memtable memtable = new Memtable();

        assertTrue(memtable.get(1).isEmpty());
    }

    // Checks that a second put on the same key replaces the old value.
    @Test
    void overwriteWins() {
        Memtable memtable = new Memtable();
        memtable.put(1, 10);
        memtable.put(1, 20);

        assertEquals(Optional.of(20), memtable.get(1));
    }

    // Checks that get returns empty after the key has been deleted.
    @Test
    void deleteMakesGetEmpty() {
        Memtable memtable = new Memtable();
        memtable.put(1, 10);
        memtable.delete(1);

        assertTrue(memtable.get(1).isEmpty());
    }

    // Checks that Integer.MIN_VALUE works as a normal key and value, not as a special delete marker.
    @Test
    void minValueIsANormalValueNotADelete() {
        Memtable memtable = new Memtable();
        memtable.put(Integer.MIN_VALUE, Integer.MIN_VALUE);

        assertEquals(Optional.of(Integer.MIN_VALUE), memtable.get(Integer.MIN_VALUE));
    }

    // Checks that range(lo, hi) includes lo and excludes hi.
    @Test
    void rangeMatchesInclusiveStartExclusiveEnd() {
        Memtable memtable = new Memtable();
        memtable.put(1, 10);
        memtable.put(2, 20);
        memtable.put(3, 30);

        NavigableMap<Integer, Integer> range = memtable.range(1, 3);

        assertEquals(List.of(1, 2), List.copyOf(range.keySet()));
        assertEquals(10, range.get(1));
        assertEquals(20, range.get(2));
    }

    // Checks that keys deleted inside the range are left out of the range result.
    @Test
    void rangeOmitsDeletedKeys() {
        Memtable memtable = new Memtable();
        memtable.put(1, 10);
        memtable.put(2, 20);
        memtable.delete(1);

        NavigableMap<Integer, Integer> range = memtable.range(1, 3);

        assertEquals(List.of(2), List.copyOf(range.keySet()));
    }

    // Checks that range(x, x) returns an empty result, since the start is inclusive and the end is exclusive.
    @Test
    void rangeIsEmptyWhenLoEqualsHi() {
        Memtable memtable = new Memtable();
        memtable.put(1, 10);

        assertTrue(memtable.range(1, 1).isEmpty());
    }

    // Checks that range throws IllegalArgumentException when lo is greater than hi.
    @Test
    void rangeThrowsWhenLoIsGreaterThanHi() {
        Memtable memtable = new Memtable();

        assertThrows(IllegalArgumentException.class, () -> memtable.range(3, 1));
    }

    // Runs 200 random put, delete, get, and range operations and checks each result against a TreeMap model.
    @Test
    void randomOpsMatchATreeMap() {
        Random random = new Random(2_026_1129L);
        Memtable memtable = new Memtable();
        TreeMap<Integer, Integer> model = new TreeMap<>();
        int[] keys = {
                Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE, 42, -7
        };
        int[] values = {
                Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE, 99
        };

        for (int i = 0; i < 200; i++) {
            int key = keys[random.nextInt(keys.length)];
            int value = values[random.nextInt(values.length)];
            int op = random.nextInt(4);
            if (op == 0) {
                memtable.put(key, value);
                model.put(key, value);
            } else if (op == 1) {
                memtable.delete(key);
                model.remove(key);
            } else if (op == 2) {
                assertEquals(Optional.ofNullable(model.get(key)), memtable.get(key), "get key=" + key);
            } else {
                int lo = keys[random.nextInt(keys.length)];
                int hi = keys[random.nextInt(keys.length)];
                if (lo > hi) {
                    assertThrows(IllegalArgumentException.class, () -> memtable.range(lo, hi));
                    assertThrows(IllegalArgumentException.class, () -> model.subMap(lo, hi));
                } else {
                    assertEquals(model.subMap(lo, hi), memtable.range(lo, hi), "range [" + lo + ", " + hi + ")");
                }
            }
        }
    }
}
