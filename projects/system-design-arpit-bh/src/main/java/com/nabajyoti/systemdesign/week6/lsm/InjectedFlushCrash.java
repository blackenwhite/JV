package com.nabajyoti.systemdesign.week6.lsm;

public final class InjectedFlushCrash extends RuntimeException {

    public InjectedFlushCrash(FlushCrashPoint point) {
        super("crashed at " + point);
    }
}