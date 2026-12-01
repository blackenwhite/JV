package com.nabajyoti.systemdesign.week6.bloom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BloomFilterTest {

    private static final int N = 10_000;
    private static final int PROBES = 100_000;

    @Test
    void rejectsNonPositiveExpectedKeys() {
        assertThrows(IllegalArgumentException.class, () -> BloomFilter.builder(0));
        assertThrows(IllegalArgumentException.class, () -> BloomFilter.builder(-1));
    }

    @Test
    void builderThenSealKeepsEveryAddedKey() {
        BloomFilter filter = BloomFilter.builder(1_000)
                .add(Integer.MIN_VALUE)
                .add(-1)
                .add(0)
                .add(1)
                .add(Integer.MAX_VALUE)
                .build();

        assertTrue(filter.mightContain(Integer.MIN_VALUE));
        assertTrue(filter.mightContain(-1));
        assertTrue(filter.mightContain(0));
        assertTrue(filter.mightContain(1));
        assertTrue(filter.mightContain(Integer.MAX_VALUE));
    }

    @Test
    void emptyFilterNeverClaimsPresent() {
        BloomFilter filter = BloomFilter.builder(1_000).build();
        for (int key = -1_000; key <= 1_000; key++) {
            assertFalse(filter.mightContain(key));
        }
    }

    @Test
    void sizesAtTenBitsPerKeyAndSevenHashes() {
        BloomFilter filter = BloomFilter.builder(N).build();
        assertEquals(100_032, filter.bitCount());
        assertEquals(7, filter.hashCount());
        assertEquals(1_563, filter.bits().length);
    }

    @Test
    void builderChangesAfterBuildDoNotLeakIntoSealedFilter() {
        BloomFilter.Builder builder = BloomFilter.builder(1_000).add(1);
        BloomFilter filter = builder.build();
        long[] sealed = filter.bits();
        builder.add(2);
        assertArrayEquals(sealed, filter.bits());
    }

    @Test
    void queriesDoNotChangeSealedBits() {
        BloomFilter filter = BloomFilter.builder(N).add(7).add(11).build();
        long[] before = filter.bits();
        for (int key = N; key < N + 1_000; key++) {
            filter.mightContain(key);
        }
        assertArrayEquals(before, filter.bits());
    }

    @Test
    void fillRatioTracksTheory() {
        BloomFilter filter = buildAll();
        int set = 0;
        for (long word : filter.bits()) {
            set += Long.bitCount(word);
        }
        double measured = set / (double) filter.bitCount();
        double theory = BloomTheory.fillRatio(filter.bitCount(), filter.hashCount(), N);
        assertTrue(Math.abs(measured - theory) < 0.01, () -> "measured fill " + measured + " vs theory " + theory);
    }

    @Test
    void falsePositiveRateTracksTheory() {
        BloomFilter filter = buildAll();
        int hits = 0;
        for (int key = N; key < N + PROBES; key++) {
            if (filter.mightContain(key)) {
                hits++;
            }
        }
        double measured = hits / (double) PROBES;
        double theory = BloomTheory.falsePositiveRate(filter.bitCount(), filter.hashCount(), N);
        double relative = Math.abs(measured - theory) / theory;
        assertTrue(relative < 0.10, () -> "measured fpr " + measured + " vs theory " + theory + " relative " + relative);
    }

    private static BloomFilter buildAll() {
        BloomFilter.Builder builder = BloomFilter.builder(N);
        for (int key = 0; key < N; key++) {
            builder.add(key);
        }
        return builder.build();
    }
}
