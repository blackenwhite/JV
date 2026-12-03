package com.nabajyoti.systemdesign.week6.lsm;

public final class InjectedCompactionCrash extends RuntimeException {

    public InjectedCompactionCrash(CompactionCrashPoint point) {
        super("crashed at " + point);
    }
}