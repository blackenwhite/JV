package com.nabajyoti.systemdesign.week6.bloom;

public final class BloomFilter {
    public static final int BITS_PER_KEY = 10;
    public static final int HASH_COUNT = 7;

    private final long[] bits;
    private final int bitCount;
    private final int hashCount;

    private BloomFilter(long[] bits, int bitCount, int hashCount) {
        this.bits = bits;
        this.bitCount = bitCount;
        this.hashCount = hashCount;
    }

    public static Builder builder(int expectedKeys) {
        return new Builder(expectedKeys);
    }

    public boolean mightContain(int key) {
        for (int index : IntHash.indexes(key, bitCount, hashCount)) {
            if ((bits[index >>> 6] & (1L << index)) == 0) {
                return false;
            }
        }
        return true;
    }

    public int bitCount() {
        return bitCount;
    }

    public int hashCount() {
        return hashCount;
    }

    long[] bits() {
        return bits.clone();
    }

    public static final class Builder {
        private final long[] bits;
        private final int bitCount;
        private final int hashCount;

        private Builder(int expectedKeys) {
            if (expectedKeys <= 0) {
                throw new IllegalArgumentException("expectedKeys must be positive");
            }
            long requiredBits = (long) expectedKeys * BITS_PER_KEY;
            this.bitCount = (int) (((requiredBits + 63) / 64) * 64);
            this.bits = new long[bitCount / 64];
            this.hashCount = HASH_COUNT;
        }

        public Builder add(int key) {
            for (int index : IntHash.indexes(key, bitCount, hashCount)) {
                bits[index >>> 6] |= 1L << index;
            }
            return this;
        }

        public BloomFilter build() {
            return new BloomFilter(bits.clone(), bitCount, hashCount);
        }
    }
}
