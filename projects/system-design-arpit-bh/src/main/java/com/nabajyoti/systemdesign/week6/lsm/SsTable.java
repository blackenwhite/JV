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
    private final FenceIndex fences;

    private SsTable(FileChannel channel, int recordCount, FenceIndex fences) {
        this.channel = channel;
        this.recordCount = recordCount;
        this.fences = fences;
    }

    public FenceIndex fenceIndex() {
        return fences;
    }

    /*
    * What this does:
        • `page.put(...)` copies each encoded record into the buffer.
        • When the buffer is full (`!hasRemaining()`), `flip` + `write` + `clear` flushes one full page.
        • After the loop, if anything is left (partial last page), flush that too.
        • Footer is still a separate write at the end, same as before.
    * */
    public static void write(Path path, NavigableMap<Integer, Entry> records) throws IOException {
        try (FileChannel channel = FileChannel.open(
                path,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE)) {
            ByteBuffer page = ByteBuffer.allocate(RecordFormat.PAGE_RECORDS * RecordFormat.RECORD_BYTES);
            for (Map.Entry<Integer, Entry> record : records.entrySet()) {
                page.put(RecordCodec.encode(record.getKey(), record.getValue()));
                if (!page.hasRemaining()) {
                    page.flip();
                    channel.write(page);
                    page.clear();
                }
            }

            if (page.position() > 0) {
                page.flip();
                channel.write(page);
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

            // fence rebuild
            int pageCount = (recordCount + RecordFormat.PAGE_RECORDS - 1) / RecordFormat.PAGE_RECORDS;
            int[] firstKeys = new int[pageCount];
            for (int page = 0; page < pageCount; page++) {
                int index = page * RecordFormat.PAGE_RECORDS;
                ByteBuffer buffer = ByteBuffer.allocate(RecordFormat.RECORD_BYTES);
                long position = (long) index * RecordFormat.RECORD_BYTES;
                readFully(channel, buffer, position);
                firstKeys[page] = RecordCodec.decode(buffer.array()).key();
            }

            return new SsTable(channel, recordCount, new FenceIndex(firstKeys));
        } catch (Exception e) {
            channel.close();
            throw e;
        }
    }

    public Optional<Entry> get(int key) throws IOException {
        lastDiskReads = 0;
        if (recordCount == 0) {
            return Optional.empty();
        }
        int page = fences.pageFor(key);
        int start = page * RecordFormat.PAGE_RECORDS;
        int end = Math.min(start + RecordFormat.PAGE_RECORDS, recordCount);

        for (int i = start; i < end; i++) {
            lastDiskReads++;
            SstRecord record = read(i);
            int cmp = Integer.compare(key, record.key());
            if (cmp == 0) {
                return Optional.of(record.entry());
            }
            if (cmp < 0) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    public int recordCount() {
        return recordCount;
    }

    public NavigableMap<Integer, Entry> allEntries() throws IOException {
        TreeMap<Integer, Entry> records = new TreeMap<>();
        for (int i = 0; i < recordCount; i++) {
            SstRecord record = read(i);
            records.put(record.key(), record.entry());
        }
        return records;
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
        if (recordCount == 0) {
            return inRange;
        }
        int page = fences.pageFor(lo);
        int start = page * RecordFormat.PAGE_RECORDS;
        for (int i = start; i < recordCount; i++) {
            SstRecord record = read(i);
            if (Integer.compare(record.key(), hi) >= 0) {
                break;
            }
            if (Integer.compare(record.key(), lo) >= 0) {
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