package com.nabajyoti.systemdesign.week6.lsm;

public final class RecordFormat {

    public static final int KEY_BYTES = 4;
    public static final int VALUE_BYTES = 4;
    public static final int FLAG_BYTES = 1;
    public static final int RECORD_BYTES = KEY_BYTES + VALUE_BYTES + FLAG_BYTES;
    public static final int FOOTER_BYTES = 8;
    public static final int PAGE_RECORDS = 455;

    public static final byte FLAG_VALUE = 0;
    public static final byte FLAG_TOMBSTONE = 1;

    public static final int MAGIC = 0x4C534D31;

    private RecordFormat() {
    }
}