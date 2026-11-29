package com.nabajyoti.systemdesign.week6.lsm;

import java.nio.ByteBuffer;

public final class RecordCodec {

    private RecordCodec() {
    }

    public static byte[] encode(int key, Entry entry) {
        ByteBuffer buffer = ByteBuffer.allocate(RecordFormat.RECORD_BYTES);
        buffer.putInt(key);
        switch (entry) {
            case Entry.Value live -> {
                buffer.putInt(live.value());
                buffer.put(RecordFormat.FLAG_VALUE);
            }
            case Entry.Tombstone ignored -> {
                buffer.putInt(0);
                buffer.put(RecordFormat.FLAG_TOMBSTONE);
            }
        }
        return buffer.array();
    }

    public static SstRecord decode(byte[] bytes) {
        if (bytes.length != RecordFormat.RECORD_BYTES) {
            throw new IllegalArgumentException("record must be " + RecordFormat.RECORD_BYTES + " bytes");
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        int key = buffer.getInt();
        int value = buffer.getInt();
        byte flag = buffer.get();
        Entry entry = switch (flag) {
            case RecordFormat.FLAG_VALUE -> new Entry.Value(value);
            case RecordFormat.FLAG_TOMBSTONE -> new Entry.Tombstone();
            default -> throw new IllegalArgumentException("unknown flag " + flag);
        };
        return new SstRecord(key, entry);
    }

    public static byte[] encodeFooter(int recordCount) {
        if (recordCount < 0) {
            throw new IllegalArgumentException("recordCount < 0");
        }
        ByteBuffer buffer = ByteBuffer.allocate(RecordFormat.FOOTER_BYTES);
        buffer.putInt(recordCount);
        buffer.putInt(RecordFormat.MAGIC);
        return buffer.array();
    }

    public static int decodeFooterRecordCount(byte[] bytes) {
        if (bytes.length != RecordFormat.FOOTER_BYTES) {
            throw new IllegalArgumentException("footer must be " + RecordFormat.FOOTER_BYTES + " bytes");
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        int recordCount = buffer.getInt();
        int magic = buffer.getInt();
        if (magic != RecordFormat.MAGIC) {
            throw new IllegalArgumentException("bad magic");
        }
        if (recordCount < 0) {
            throw new IllegalArgumentException("recordCount < 0");
        }
        return recordCount;
    }
}