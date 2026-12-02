package com.nabajyoti.systemdesign.week6.lsm;

import java.util.Arrays;

public final class FenceIndex {

    private final int[] firstKeys;

    public FenceIndex(int[] firstKeys) {
        this.firstKeys = Arrays.copyOf(firstKeys, firstKeys.length);
        for (int i = 1; i < this.firstKeys.length; i++) {
            if (Integer.compare(this.firstKeys[i], this.firstKeys[i - 1]) <= 0) {
                throw new IllegalArgumentException("first keys must be strictly increasing");
            }
        }
    }

    public int pageCount() {
        return firstKeys.length;
    }

    public int firstKey(int page) {
        return firstKeys[page];
    }

    public int pageFor(int key) {
        if (firstKeys.length == 0) {
            return 0;
        }
        int low = 0;
        int high = firstKeys.length - 1;
        int page = 0;
        while (low <= high) {
            int mid = low + (high - low) / 2;
            if (Integer.compare(firstKeys[mid], key) <= 0) {
                page = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return page;
    }
}
