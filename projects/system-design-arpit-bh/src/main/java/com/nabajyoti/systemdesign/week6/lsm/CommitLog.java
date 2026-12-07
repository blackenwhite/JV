package com.nabajyoti.systemdesign.week6.lsm;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.DirectoryStream;
import java.nio.file.StandardCopyOption;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CommitLog implements Closeable {

    static final String FILE_NAME = "WAL";
    private static final String FORCED_LENGTH_NAME = "WAL.forced";
    private static final Pattern SEALED_FILE = Pattern.compile("WAL\\.(\\d+)");


    private final Path directory;
    private final Path forcedLengthFile;
    private FileChannel channel;
    private long generation;
    private long forcedLength;
    private long appendedLength;

    private WalCrashPoint crashPoint = WalCrashPoint.NEVER;
    private boolean failNextAppend;
    private boolean failNextForce;

    private CommitLog(Path directory, FileChannel channel, long generation) {
        this.directory = directory;
        this.forcedLengthFile = directory.resolve(FORCED_LENGTH_NAME);
        this.channel = channel;
        this.generation = generation;
    }

    static CommitLog open(Path directory) throws IOException {
        return open(directory, -1);
    }

    static CommitLog open(Path directory, long walFloor) throws IOException {
        if (walFloor < -1) {
            throw new IllegalArgumentException("walFloor must be at least -1");
        }
        long generation = nextGeneration(directory, walFloor);
        FileChannel channel = openLiveChannel(directory);
        CommitLog log = new CommitLog(directory, channel, generation);
        try {
            log.pruneThrough(walFloor);
            return log;
        } catch (IOException failure) {
            try {
                log.close();
            } catch (IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    private static long nextGeneration(Path directory, long walFloor) throws IOException {
        long highestGeneration = walFloor;
        for (long sealedGeneration : sealedFiles(directory).keySet()) {
            highestGeneration = Math.max(highestGeneration, sealedGeneration);
        }
        if (highestGeneration == Long.MAX_VALUE) {
            throw new IOException("WAL generation exhausted");
        }
        return highestGeneration + 1;
    }

    private static NavigableMap<Long, Path> sealedFiles(Path directory) throws IOException {
        NavigableMap<Long, Path> files = new TreeMap<>();
        try (DirectoryStream<Path> paths =
                     Files.newDirectoryStream(directory, FILE_NAME + ".*")) {
            for (Path path : paths) {
                Matcher match = SEALED_FILE.matcher(path.getFileName().toString());
                if (match.matches()) {
                    files.put(Long.parseLong(match.group(1)), path);
                }
            }
        }
        return files;
    }

    private static FileChannel openLiveChannel(Path directory) throws IOException {
        return FileChannel.open(
                directory.resolve(FILE_NAME),
                StandardOpenOption.CREATE,
                StandardOpenOption.READ,
                StandardOpenOption.WRITE
        );
    }

    void injectCrash(WalCrashPoint point) {
        this.crashPoint = point;
    }

    synchronized void failNextAppend() {
        failNextAppend = true;
    }

    synchronized void failNextForce() {
        failNextForce = true;
    }

    synchronized long append(int key, Entry entry) throws IOException {
        ensureChannelOpen();
        if (failNextAppend) {
            failNextAppend = false;
            throw new IOException("wal append failed");
        }
        ByteBuffer buffer = ByteBuffer.wrap(RecordCodec.encode(key, entry));
        channel.position(appendedLength);
        writeFully(buffer);
        if (crashPoint == WalCrashPoint.AFTER_APPEND_BEFORE_FORCE) {
            throw new InjectedWalCrash(crashPoint);
        }
        appendedLength += RecordFormat.RECORD_BYTES;
        return appendedLength;
    }

    synchronized void forceThrough(long length) throws IOException {
        ensureChannelOpen();
        if (failNextForce) {
            failNextForce = false;
            channel.truncate(forcedLength);
            appendedLength = forcedLength;
            throw new IOException("wal force failed");
        }
        channel.force(true);
        if (length > forcedLength) {
            forcedLength = length;
            writeForcedLength(generation, forcedLength);
        }
    }

    void replayInto(Memtable memtable) throws IOException {
        ensureChannelOpen();
        for (Path sealedFile : sealedFiles(directory).values()) {
            try (FileChannel sealedChannel =
                         FileChannel.open(sealedFile, StandardOpenOption.READ)) {
                long size = sealedChannel.size();
                if (size % RecordFormat.RECORD_BYTES != 0) {
                    throw new IOException("sealed WAL contains a partial record: " + sealedFile);
                }
                replayRecords(sealedChannel, size, memtable);
            }
        }

        long size = channel.size();
        long readable = Math.min(size, readForcedLength(generation));
        readable -= readable % RecordFormat.RECORD_BYTES;
        replayRecords(channel, readable, memtable);
        if (size != readable) {
            channel.truncate(readable);
            channel.force(true);
            writeForcedLength(generation, readable);
        }
        forcedLength = readable;
        appendedLength = readable;
        channel.position(readable);
    }

    private static void replayRecords(
            FileChannel source, long length, Memtable memtable) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(RecordFormat.RECORD_BYTES);
        long position = 0;
        while (position < length) {
            buffer.clear();
            readFully(source, buffer, position);
            SstRecord record = RecordCodec.decode(buffer.array());
            switch (record.entry()) {
                case Entry.Value live -> memtable.put(record.key(), live.value());
                case Entry.Tombstone ignored -> memtable.delete(record.key());
            }
            position += RecordFormat.RECORD_BYTES;
        }
    }

    synchronized long forcedEnd() {
        return forcedLength;
    }

    synchronized void dropThrough(long prefixEnd) throws IOException {
        ensureChannelOpen();
        if (prefixEnd <= 0) {
            return;
        }
        if (prefixEnd > appendedLength) {
            throw new IOException("wal prefix past the appended log");
        }
        long keep = appendedLength - prefixEnd;
        if (keep > Integer.MAX_VALUE) {
            throw new IOException("wal tail does not fit in memory");
        }
        ByteBuffer tail = ByteBuffer.allocate((int) keep);
        if (keep > 0) {
            readFully(tail, prefixEnd);
            tail.flip();
        }
        channel.truncate(0);
        channel.position(0);
        if (keep > 0) {
            writeFully(tail);
        }
        channel.force(true);
        appendedLength = keep;
        forcedLength = prefixEnd > forcedLength ? 0 : forcedLength - prefixEnd;
        writeForcedLength(generation, forcedLength);
        channel.position(appendedLength);
    }

    synchronized void retire(Seal seal) throws IOException {
        if (seal.generation() >= generation) {
            throw new IOException("cannot retire the live WAL generation");
        }
        pruneThrough(seal.generation());
    }

    synchronized void pruneThrough(long floor) throws IOException {
        if (floor < -1) {
            throw new IllegalArgumentException("walFloor must be at least -1");
        }
        if (floor == -1) {
            return;
        }
        if (floor >= generation) {
            throw new IOException("cannot prune the live WAL generation");
        }
        for (Path sealedFile : sealedFiles(directory).headMap(floor, true).values()) {
            Files.deleteIfExists(sealedFile);
        }
    }

    @Override
    public synchronized void close() throws IOException {
        if (channel != null) {
            FileChannel openChannel = channel;
            channel = null;
            openChannel.close();
        }
    }

    record Seal(long generation) {
    }

    synchronized Seal sealCurrent() throws IOException {
        ensureChannelOpen();
        if(generation == Long.MAX_VALUE) {
            throw new IOException("WAL generation exhausted");
        }

        long sealedGeneration = generation;
        Path sealedFile = directory.resolve(FILE_NAME + "." + sealedGeneration);
        if (Files.exists(sealedFile)) {
            throw new IOException("sealed WAL generation already exists: " + sealedFile);
        }

        channel.force(true);
        Files.move(
                directory.resolve(FILE_NAME),
                sealedFile,
                StandardCopyOption.ATOMIC_MOVE
        );

        generation = sealedGeneration + 1;
        appendedLength = 0;
        forcedLength = 0;

        FileChannel sealedChannel = channel;
        channel = null;
        sealedChannel.close();
        ensureChannelOpen();

        return new Seal(sealedGeneration);
    }

    private void writeFully(ByteBuffer buffer) throws IOException {
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
    }

    private void readFully(ByteBuffer buffer, long position) throws IOException {
        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, position + buffer.position());
            if (read < 0) {
                throw new IOException("short read");
            }
        }
    }

    private static void readFully(FileChannel source, ByteBuffer buffer, long position)
            throws IOException {
        while (buffer.hasRemaining()) {
            int read = source.read(buffer, position + buffer.position());
            if (read < 0) {
                throw new IOException("short read");
            }
        }
    }

    private void ensureChannelOpen() throws IOException {
        if (channel == null || !channel.isOpen()) {
            channel = openLiveChannel(directory);
        }
    }

    private long readForcedLength(long liveGeneration) throws IOException {
        if (Files.notExists(forcedLengthFile)) {
            return 0;
        }
        byte[] bytes = Files.readAllBytes(forcedLengthFile);
        ByteBuffer buffer = ByteBuffer.wrap(bytes);

        if (bytes.length == Long.BYTES) {
            long length = buffer.getLong();
            return liveGeneration == 0 && length >= 0 ? length : 0;
        }
        if (bytes.length != 2 * Long.BYTES) {
            return 0;
        }

        long storedGeneration = buffer.getLong();
        long length = buffer.getLong();
        return storedGeneration == liveGeneration && length >= 0 ? length : 0;
    }

    private void writeForcedLength(long liveGeneration, long length) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(2 * Long.BYTES);
        buffer.putLong(liveGeneration);
        buffer.putLong(length);
        Files.write(forcedLengthFile, buffer.array());
    }
}
