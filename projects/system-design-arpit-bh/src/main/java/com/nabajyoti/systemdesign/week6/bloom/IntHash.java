package com.nabajyoti.systemdesign.week6.bloom;

public final class IntHash {
    private static final long SEED = 0x9E3779B97F4A7C15L;

    private IntHash() {}

    public static int[] indexes(int key, int m, int k) {
        if (m <= 0 || k <= 0) {
            throw new IllegalArgumentException("m and k must be positive");
        }

        long h = fmix64(key + SEED);
        int h1 = (int) h;
        int h2 = (int) (h >>> 32);
        if (h2 == 0) {
            h2 = 1;
        }

        int[] indexes = new int[k];
        for (int i = 0; i < k; i++) {
            indexes[i] = (int) Math.floorMod(h1 + (long) i * h2, m);
        }
        return indexes;
    }

    private static long fmix64(long value) {
        long h = value;
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        h *= 0xc4ceb9fe1a85ec53L;
        h ^= h >>> 33;
        return h;
    }
}
