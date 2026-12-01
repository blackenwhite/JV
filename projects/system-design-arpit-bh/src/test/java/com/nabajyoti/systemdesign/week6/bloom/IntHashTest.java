package com.nabajyoti.systemdesign.week6.bloom;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IntHashTest {

    @Test
    void rejectsNonPositiveMOrK() {
        assertThrows(IllegalArgumentException.class, () -> IntHash.indexes(0, 0, 7));
        assertThrows(IllegalArgumentException.class, () -> IntHash.indexes(0, 1000, 0));
    }

    @Test
    void keyZeroYieldsKDistinctIndexes() {
        int[] indexes = IntHash.indexes(0, 1000, 7);
        Set<Integer> unique = new HashSet<>();
        for (int index : indexes) {
            unique.add(index);
        }
        assertEquals(7, unique.size());
    }

    @Test
    void matchesDecisionTwelveVector() {
        assertArrayEquals(new int[] {794, 307, 820, 333, 846, 359, 872}, IntHash.indexes(0, 1000, 7));
        assertArrayEquals(new int[] {127, 511, 895, 279, 663, 47, 431}, IntHash.indexes(42, 1000, 7));
    }

    @Test
    void sameKeySameIndexes() {
        assertArrayEquals(IntHash.indexes(-7, 997, 5), IntHash.indexes(-7, 997, 5));
    }

    @Test
    void extremeKeysStayInRange() {
        int[] keys = {Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE};
        int[] sizes = {7, 1000, 100_003};
        for (int m : sizes) {
            for (int key : keys) {
                int[] indexes = IntHash.indexes(key, m, 7);
                assertEquals(7, indexes.length);
                for (int index : indexes) {
                    assertEquals(index, Math.floorMod(index, m));
                }
            }
        }
    }
}
