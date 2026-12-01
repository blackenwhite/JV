package com.nabajyoti.systemdesign.week6.bloom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class IntHashQualityTest {

    private static final int N = 10_000;
    private static final int M = 100_000;
    private static final int K = 7;
    private static final int PROBES = 100_000;

    @Test
    void fillRatioTracksTheoryOnSequentialKeys() {
        boolean[] bits = build(0, N);
        int set = 0;
        for (boolean bit : bits) {
            if (bit) {
                set++;
            }
        }
        double measured = set / (double) M;
        double theory = BloomTheory.fillRatio(M, K, N);
        assertTrue(Math.abs(measured - theory) < 0.01, () -> "measured fill " + measured + " vs theory " + theory);
    }

    @Test
    void falsePositiveRateTracksTheoryOnSequentialKeys() {
        boolean[] bits = build(0, N);
        int hits = 0;
        for (int key = N; key < N + PROBES; key++) {
            if (contains(bits, key)) {
                hits++;
            }
        }
        double measured = hits / (double) PROBES;
        double theory = BloomTheory.falsePositiveRate(M, K, N);
        double relative = Math.abs(measured - theory) / theory;
        assertTrue(relative < 0.10, () -> "measured fpr " + measured + " vs theory " + theory + " relative " + relative);
    }

    private static boolean[] build(int from, int to) {
        boolean[] bits = new boolean[M];
        for (int key = from; key < to; key++) {
            for (int index : IntHash.indexes(key, M, K)) {
                bits[index] = true;
            }
        }
        return bits;
    }

    private static boolean contains(boolean[] bits, int key) {
        for (int index : IntHash.indexes(key, M, K)) {
            if (!bits[index]) {
                return false;
            }
        }
        return true;
    }
}
