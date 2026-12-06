package com.nabajyoti.systemdesign.week6.lsm;

import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.nio.file.DirectoryStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LsmStore implements Closeable {

    private final Path directory;
    private final Memtable memtable = new Memtable();
    private CommitLog log;
    private long nextRunId = 1;
    private Manifest manifest = Manifest.empty();
    static final int MEMTABLE_RECORD_LIMIT = 1000;
    static final int FLUSH_LEVEL = 1;
    private static final Pattern RUN_FILE = Pattern.compile("run-(\\d+)\\.sst");
    private boolean closed;
    private int lastGetRunsProbed;
    private int lastGetDiskReads;
    private long lastFlushBytesWritten;
    private long bytesWritten;
    private final NavigableMap<Integer, SsTable> runs = new TreeMap<>();
    private CompactionCrashPoint compactionCrash = CompactionCrashPoint.NEVER;

    private LsmStore (Path directory) {
        this.directory = directory;
    }

    public static LsmStore open(Path directory) throws IOException {
        Files.createDirectories(directory);
        LsmStore store = new LsmStore(directory);
        try {
            store.recover();
            store.log = CommitLog.open(directory);
            store.log.replayInto(store.memtable);
            return store;
        } catch (IOException | RuntimeException error) {
            store.closeQuietly();
            throw error;
        }
    }

    public void put(int key, int value) throws IOException {
        ensureOpen();
        log.appendAndForce(key, new Entry.Value(value));
        memtable.put(key, value);
        flushIfFull();
    }

    public void delete(int key) throws IOException {
        ensureOpen();
        log.appendAndForce(key, new Entry.Tombstone());
        memtable.delete(key);
        flushIfFull();
    }

    private void flushIfFull() throws IOException {
        if (memtable.size() >= MEMTABLE_RECORD_LIMIT) {
            flush();
        }
    }

    public Optional<Integer> get(int key) throws IOException {
        ensureOpen();
        lastGetRunsProbed = 0;
        lastGetDiskReads = 0;
        Optional<Entry> inMemtable = memtable.entry(key);
        if(inMemtable.isPresent()) {
            return visible(inMemtable.get());
        }

        for (SsTable run : runs.values()) {
            if (!run.mightContain(key)) {
                continue;
            }
            lastGetRunsProbed++;
            Optional<Entry> inRun = run.get(key);
            lastGetDiskReads += run.lastDiskReads();
            if (inRun.isPresent()) {
                return visible(inRun.get());
            }
        }
        return Optional.empty();
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        try {
            flush();
            IOException failure = null;
            for (SsTable run : runs.values()) {
                try {
                    run.close();
                } catch (IOException e) {
                    if (failure == null) {
                        failure = e;
                    } else {
                        failure.addSuppressed(e);
                    }
                }
            }
            runs.clear();
            if (failure != null) {
                throw failure;
            }
        } finally {
            if (log != null) {
                try {
                    log.close();
                } catch (IOException ignored) {
                }
                log = null;
            }
            closed = true;
        }
    }

    public NavigableMap<Integer, Integer> range(int lo, int hi) throws IOException {
        ensureOpen();
        if (lo > hi) {
            throw new IllegalArgumentException("lo > hi");
        }
        TreeMap<Integer, Entry> newest = new TreeMap<>();
        newest.putAll(memtable.snapshot().subMap(lo, hi));
        for (SsTable run : runs.values()) {
            for (var record : run.entriesInRange(lo, hi).entrySet()) {
                newest.putIfAbsent(record.getKey(), record.getValue());
            }
        }
        TreeMap<Integer, Integer> live = new TreeMap<>();
        for (var record : newest.entrySet()) {
            if (record.getValue() instanceof Entry.Value value) {
                live.put(record.getKey(), value.value());
            }
        }
        return live;
    }

    private static Optional<Integer> visible(Entry entry) {
        return switch (entry) {
            case Entry.Tombstone ignored -> Optional.empty();
            case Entry.Value  live -> Optional.of(live.value());
        };
    }

//    used by recovery tests to inject a crash

    public void flush() throws IOException {
        flush(FlushCrashPoint.NEVER);
    }


    public void flush(FlushCrashPoint crashAt) throws IOException {
        ensureOpen();
        lastFlushBytesWritten = 0;
        if (memtable.isEmpty()) {
            return;
        }
        log.dropForcedRecords();
        Long supersededRunId = manifest.runIdAt(FLUSH_LEVEL).orElse(null);
        NavigableMap<Integer, Entry> records = memtable.snapshot();
        if (supersededRunId != null) {
            String supersededFile = "run-" + supersededRunId + ".sst";
            try (SsTable old = SsTable.open(directory.resolve(supersededFile))) {
                records = Compaction.merge(records, old.allEntries(), false);
            }
        }

        long id = nextRunId++;
        Path tmp = directory.resolve("run-" + id + ".sst.tmp");
        Path sst = directory.resolve("run-" + id + ".sst");
        SsTable.write(tmp, records);
        lastFlushBytesWritten = Files.size(tmp);
        bytesWritten += lastFlushBytesWritten;
        crashIf(crashAt, FlushCrashPoint.AFTER_WRITE_TMP);
        try (FileChannel channel = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
        crashIf(crashAt, FlushCrashPoint.AFTER_FSYNC);
        Files.move(tmp, sst, StandardCopyOption.ATOMIC_MOVE);
        crashIf(crashAt, FlushCrashPoint.AFTER_RUN_RENAME);

        manifest = manifest.withRun(FLUSH_LEVEL, id);
        Manifest.write(directory, manifest);
        crashIf(crashAt, FlushCrashPoint.AFTER_RENAME);

        SsTable stale = runs.put(FLUSH_LEVEL, SsTable.open(sst));
        if (stale != null) {
            stale.close();
        }
        if (supersededRunId != null) {
            Files.deleteIfExists(directory.resolve("run-" + supersededRunId + ".sst"));
        }
        crashIf(crashAt, FlushCrashPoint.AFTER_ADD_RUN);
        memtable.clear();
        cascadeFrom(FLUSH_LEVEL);
    }

    private void cascadeFrom(int level) throws IOException {
        while (true) {
            SsTable run = runs.get(level);
            if (run == null || run.recordCount() <= Compaction.recordCapacity(level)) {
                return;
            }
            compactInto(level);
            level++;
        }
    }

    private void compactInto(int level) throws IOException {
        int target = level + 1;
        SsTable newer = runs.get(level);
        SsTable older = runs.get(target);

        NavigableMap<Integer, Entry> newerRecords = newer.allEntries();
        NavigableMap<Integer, Entry> olderRecords =
                older == null ? new TreeMap<>() : older.allEntries();
        boolean dropTombstones = target >= manifest.bottomLevel();
        NavigableMap<Integer, Entry> merged =
                Compaction.merge(newerRecords, olderRecords, dropTombstones);

        long id = nextRunId++;
        Path tmp = directory.resolve("run-" + id + ".sst.tmp");
        Path sst = directory.resolve("run-" + id + ".sst");
        SsTable.write(tmp, merged);
        bytesWritten += Files.size(tmp);
        crashIf(CompactionCrashPoint.AFTER_WRITE_TMP);
        try (FileChannel channel = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
        crashIf(CompactionCrashPoint.AFTER_FSYNC);
        Files.move(tmp, sst, StandardCopyOption.ATOMIC_MOVE);
        crashIf(CompactionCrashPoint.AFTER_RENAME);

        Long supersededNewer = manifest.runIdAt(level).orElse(null);
        Long supersededOlder = manifest.runIdAt(target).orElse(null);
        manifest = manifest.withRun(target, id).withoutLevel(level);
        Manifest.writeTmp(directory, manifest);
        crashIf(CompactionCrashPoint.AFTER_WRITE_MANIFEST_TMP);
        Manifest.fsyncTmp(directory);
        crashIf(CompactionCrashPoint.AFTER_MANIFEST_FSYNC);
        Manifest.renameTmp(directory);
        crashIf(CompactionCrashPoint.AFTER_MANIFEST_RENAME);

        runs.remove(level);
        newer.close();
        SsTable displaced = runs.put(target, SsTable.open(sst));
        if (displaced != null) {
            displaced.close();
        }
        deleteRunFile(supersededNewer);
        crashIf(CompactionCrashPoint.AFTER_PARTIAL_DELETE_OLD);
        deleteRunFile(supersededOlder);
    }

    // only used for testing crash scenarios, so package private
    void injectCompactionCrash(CompactionCrashPoint point) {
        this.compactionCrash = point;
    }

    void injectWalCrash(WalCrashPoint point) {
        log.injectCrash(point);
    }

    private void crashIf(CompactionCrashPoint point) {
        if (compactionCrash == point) {
            throw new InjectedCompactionCrash(point);
        }
    }

    private void deleteRunFile(Long runId) throws IOException {
        if (runId != null) {
            Files.deleteIfExists(directory.resolve("run-" + runId + ".sst"));
        }
    }

    private static void crashIf(FlushCrashPoint actual, FlushCrashPoint point) {
        if (actual == point) {
            throw new InjectedFlushCrash(point);
        }
    }

    private void recover() throws IOException {
        List<Path> tmpFiles = new ArrayList<>();
        List<Path> runFiles = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path path : stream) {
                String name = path.getFileName().toString();
                if (name.endsWith(".tmp")) {
                    tmpFiles.add(path);
                    continue;
                }
                Matcher matcher = RUN_FILE.matcher(name);
                if (matcher.matches()) {
                    runFiles.add(path);
                }
            }
        }
        for (Path tmp : tmpFiles) {
            Files.deleteIfExists(tmp);
        }
        Optional<Manifest> persisted = Manifest.read(directory);
        if (persisted.isEmpty()) {
            manifest = Manifest.empty();
            nextRunId = 1;
            for (Path run : runFiles) {
                Files.deleteIfExists(run);
            }
            return;
        }
        manifest = persisted.get();
        nextRunId = manifest.nextRunId();
        Set<Long> listed = new HashSet<>(manifest.runIdByLevel().values());
        for (Path run : runFiles) {
            Matcher matcher = RUN_FILE.matcher(run.getFileName().toString());
            if (!matcher.matches()) {
                continue;
            }
            long id = Long.parseLong(matcher.group(1));
            if (!listed.contains(id)) {
                Files.deleteIfExists(run);
            }
        }
        for (var assignment : manifest.runIdByLevel().entrySet()) {
            long runId = assignment.getValue();
            runs.put(assignment.getKey(), SsTable.open(directory.resolve("run-" + runId + ".sst")));
        }
    }

    public int lastGetRunsProbed() {
        return lastGetRunsProbed;
    }

    public int lastGetDiskReads() {
        return lastGetDiskReads;
    }

    public long lastFlushBytesWritten() {
        return lastFlushBytesWritten;
    }

    public long bytesWritten() {
        return bytesWritten;
    }

    public int memtableSize() {
        return memtable.size();
    }

    public int runCount() {
        return runs.size();
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("closed");
        }
    }

    private void closeQuietly() {
        try {
            close();
        } catch (IOException ignored) {
        }
    }

}