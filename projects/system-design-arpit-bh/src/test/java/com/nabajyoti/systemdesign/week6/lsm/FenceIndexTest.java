package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FenceIndexTest {

    @Test
    void emptyIndexReturnsPageZero() {
        FenceIndex fences = new FenceIndex(new int[0]);

        assertEquals(0, fences.pageCount());
        assertEquals(0, fences.pageFor(0));
        assertEquals(0, fences.pageFor(Integer.MIN_VALUE));
    }

    @Test
    void pageForReturnsThePageWhoseFirstKeyIsNotAfterTheKey() {
        int[] firstKeys = {0, 455, 910};
        FenceIndex fences = new FenceIndex(firstKeys);

        assertEquals(0, fences.pageFor(Integer.MIN_VALUE));
        assertEquals(0, fences.pageFor(-1));
        assertEquals(0, fences.pageFor(0));
        assertEquals(0, fences.pageFor(454));
        assertEquals(1, fences.pageFor(455));
        assertEquals(1, fences.pageFor(909));
        assertEquals(2, fences.pageFor(910));
        assertEquals(2, fences.pageFor(Integer.MAX_VALUE));
    }

    @Test
    void rejectsNonIncreasingFirstKeys() {
        assertThrows(IllegalArgumentException.class, () -> new FenceIndex(new int[] {1, 1}));
        assertThrows(IllegalArgumentException.class, () -> new FenceIndex(new int[] {2, 1}));
    }
}
