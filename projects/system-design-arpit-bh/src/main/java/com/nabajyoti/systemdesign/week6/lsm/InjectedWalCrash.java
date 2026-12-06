package com.nabajyoti.systemdesign.week6.lsm;

public final class InjectedWalCrash extends RuntimeException {

    public InjectedWalCrash(WalCrashPoint point) {
        super("crashed at " + point);
    }
}
