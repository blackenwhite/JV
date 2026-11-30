package com.nabajyoti.systemdesign.week6.lsm;

public enum FlushCrashPoint {
    NEVER,
    AFTER_WRITE_TMP,
    AFTER_FSYNC,
    AFTER_RENAME,
    AFTER_ADD_RUN
}