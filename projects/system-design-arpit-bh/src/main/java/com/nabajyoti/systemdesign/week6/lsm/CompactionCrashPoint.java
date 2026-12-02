package com.nabajyoti.systemdesign.week6.lsm;

public enum CompactionCrashPoint {
    NEVER,
    AFTER_WRITE_TMP,
    AFTER_FSYNC,
    AFTER_RENAME,
    AFTER_WRITE_MANIFEST_TMP,
    AFTER_MANIFEST_FSYNC,
    AFTER_MANIFEST_RENAME,
    AFTER_PARTIAL_DELETE_OLD
}
