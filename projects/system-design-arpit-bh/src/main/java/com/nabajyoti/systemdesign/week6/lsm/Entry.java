package com.nabajyoti.systemdesign.week6.lsm;

public sealed interface Entry {
    record Value(int value) implements Entry {
    }

    record Tombstone() implements Entry {
    }
}