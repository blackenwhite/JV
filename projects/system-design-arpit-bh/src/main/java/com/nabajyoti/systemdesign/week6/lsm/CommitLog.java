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
        long generation = nextGeneration(directory);
        FileChannel channel = openLiveChannel(directory);
        return new CommitLog(directory, channel, generation);
    }

    private static long nextGeneration(Path directory) throws IOException {
        long highestGeneration = -1;
        try (DirectoryStream<Path> files =
                     Files.newDirectoryStream(directory, FILE_NAME + ".*")) {
            for (Path file : files) {
                Matcher match = SEALED_FILE.matcher(file.getFileName().toString());
                if (match.matches()) {
                    highestGeneration = Math.max(highestGeneration, Long.parseLong(match.group(1)));
                }
            }
        }
        if (highestGeneration == Long.MAX_VALUE) {
            // TODO: fix this, find someway of getting the next id
            // but for our throughput: 50K writes per second, it wont run out in a long long time
            // so we are safe about this
            throw new IOException("WAL generation exhausted");
        }
        return highestGeneration + 1;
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
            writeForcedLength(forcedLength);
        }
    }

    void replayInto(Memtable memtable) throws IOException {
        ensureChannelOpen();
        long size = channel.size();
        long readable = Math.min(size, readForcedLength());
        readable -= readable % RecordFormat.RECORD_BYTES;
        ByteBuffer buffer = ByteBuffer.allocate(RecordFormat.RECORD_BYTES);
        long position = 0;
        while (position < readable) {
            buffer.clear();
            readFully(buffer, position);
            SstRecord record = RecordCodec.decode(buffer.array());
            switch (record.entry()) {
                case Entry.Value live -> memtable.put(record.key(), live.value());
                case Entry.Tombstone ignored -> memtable.delete(record.key());
            }
            position += RecordFormat.RECORD_BYTES;
        }
        if (size != readable) {
            channel.truncate(readable);
            channel.force(true);
            writeForcedLength(readable);
        }
        forcedLength = readable;
        appendedLength = readable;
        channel.position(readable);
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
        writeForcedLength(forcedLength);
        channel.position(appendedLength);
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

    private void ensureChannelOpen() throws IOException {
        if (channel == null || !channel.isOpen()) {
            channel = openLiveChannel(directory);
        }
    }

    private long readForcedLength() throws IOException {
        if (Files.notExists(forcedLengthFile)) {
            return 0;
        }
        ByteBuffer buffer = ByteBuffer.wrap(Files.readAllBytes(forcedLengthFile));
        if (buffer.remaining() < Long.BYTES) {
            return 0;
        }
        return buffer.getLong();
    }

    private void writeForcedLength(long length) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(Long.BYTES);
        buffer.putLong(length);
        Files.write(forcedLengthFile, buffer.array());
    }
}
