package com.nabajyoti.systemdesign.week6.lsm;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;

public final class SsTable implements Closeable {

    private final FileChannel channel;
    private final int recordCount;
    private int lastDiskReads;

    private SsTable(FileChannel channel, int recordCount) {
        this.channel = channel;
        this.recordCount = recordCount;
    }

    public static void write(Path path, NavigableMap<Integer, Entry> records) throws IOException {
        try (FileChannel channel = FileChannel.open(
                path,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING, // if that file already exists, wipe its contents first.
                StandardOpenOption.WRITE)) {
            for (Map.Entry<Integer, Entry> record : records.entrySet()) {
                channel.write(ByteBuffer.wrap(RecordCodec.encode(record.getKey(), record.getValue())));
            }
            channel.write(ByteBuffer.wrap(RecordCodec.encodeFooter(records.size())));
        }
    }

    public static SsTable open(Path path) throws IOException {
        FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
        try {
            long size = channel.size();
            if (size < RecordFormat.FOOTER_BYTES) {
                throw new IllegalArgumentException("file too small");
            }
            if ((size - RecordFormat.FOOTER_BYTES) % RecordFormat.RECORD_BYTES != 0) {
                throw new IllegalArgumentException("truncated record");
            }
            ByteBuffer footer = ByteBuffer.allocate(RecordFormat.FOOTER_BYTES);
            readFully(channel, footer, size - RecordFormat.FOOTER_BYTES);
            int recordCount = RecordCodec.decodeFooterRecordCount(footer.array());
            long expected = (long) recordCount * RecordFormat.RECORD_BYTES + RecordFormat.FOOTER_BYTES;
            if (expected != size) {
                throw new IllegalArgumentException("footer count does not match file size");
            }
            return new SsTable(channel, recordCount);
        } catch (Exception e) {
            channel.close();
            throw e;
        }
    }

    public Optional<Entry> get(int key) throws IOException {
        lastDiskReads = 0;
        int low = 0;
        int high = recordCount - 1;
        while (low <= high) {
            int mid = low + (high - low) / 2;
            lastDiskReads++;
            SstRecord record = read(mid);
            int cmp = Integer.compare(key, record.key());
            if (cmp == 0) {
                return Optional.of(record.entry());
            }
            if (cmp < 0) {
                high = mid - 1;
            } else {
                low = mid + 1;
            }
        }
        return Optional.empty();
    }

    public int recordCount() {
        return recordCount;
    }

    public int lastDiskReads() {
        return lastDiskReads;
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }

    public NavigableMap<Integer, Entry> entriesInRange(int lo, int hi) throws IOException {
        if (lo > hi) {
            throw new IllegalArgumentException("lo > hi");
        }
        TreeMap<Integer, Entry> inRange = new TreeMap<>();
        for (int i = 0; i < recordCount; i++) {
            SstRecord record = read(i);
            if (Integer.compare(record.key(), lo) >= 0 && Integer.compare(record.key(), hi) < 0) {
                inRange.put(record.key(), record.entry());
            }
        }
        return inRange;
    }

    private SstRecord read(int index) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(RecordFormat.RECORD_BYTES);
        long position = (long) index * RecordFormat.RECORD_BYTES;
        readFully(channel, buffer, position);
        return RecordCodec.decode(buffer.array());
    }

    private static void readFully(FileChannel channel, ByteBuffer buffer, long position) throws IOException {
        int read = channel.read(buffer, position);
        if (read != buffer.capacity()) {
            throw new IOException("short read");
        }
    }
}