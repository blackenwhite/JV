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
import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LsmStore implements Closeable {

    private final Path directory;
    private final Memtable memtable = new Memtable();
    private final List<SsTable> runs = new ArrayList<>();
    private long nextRunId = 1;
    private Manifest manifest = Manifest.empty();
    private int nextLevel = 1;
    static final int MEMTABLE_RECORD_LIMIT = 1000;
    private static final Pattern RUN_FILE = Pattern.compile("run-(\\d+)\\.sst");
    private boolean closed;
    private int lastGetRunsProbed;
    private int lastGetDiskReads;
    private long lastFlushBytesWritten;

    private LsmStore (Path directory) {
        this.directory = directory;
    }

    public static LsmStore open(Path directory) throws IOException {
        Files.createDirectories(directory);
        LsmStore store = new LsmStore(directory);
        store.recover();
        return store;
    }

    public void put(int key, int value) throws IOException {
        ensureOpen();
        memtable.put(key, value);
        flushIfFull();
    }

    public void delete(int key) throws IOException {
        ensureOpen();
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

        for(int i=runs.size()-1; i>=0;i--) {
            lastGetRunsProbed++;
            Optional<Entry> inRun = runs.get(i).get(key);
            lastGetDiskReads += runs.get(i).lastDiskReads();
            if(inRun.isPresent()) {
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
            for (SsTable run : runs) {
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
        for (int i = runs.size() - 1; i >= 0; i--) {
            for (var record : runs.get(i).entriesInRange(lo, hi).entrySet()) {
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
        long id = nextRunId++;
        Path tmp = directory.resolve("run-" + id + ".sst.tmp");
        Path sst = directory.resolve("run-" + id + ".sst");
        SsTable.write(tmp, memtable.snapshot());
        lastFlushBytesWritten = Files.size(tmp);
        crashIf(crashAt, FlushCrashPoint.AFTER_WRITE_TMP);
        try (FileChannel channel = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
        crashIf(crashAt, FlushCrashPoint.AFTER_FSYNC);
        Files.move(tmp, sst, StandardCopyOption.ATOMIC_MOVE);
        crashIf(crashAt, FlushCrashPoint.AFTER_RUN_RENAME);
        manifest = manifest.withRun(nextLevel++, id);
        Manifest.write(directory, manifest);
        crashIf(crashAt, FlushCrashPoint.AFTER_RENAME);
        runs.add(SsTable.open(sst));
        crashIf(crashAt, FlushCrashPoint.AFTER_ADD_RUN);
        memtable.clear();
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
            nextLevel = 1;
            for (Path run : runFiles) {
                Files.deleteIfExists(run);
            }
            return;
        }
        manifest = persisted.get();
        nextRunId = manifest.nextRunId();
        nextLevel = manifest.runIdByLevel().isEmpty() ? 1 : manifest.bottomLevel() + 1;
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
        List<Long> runIds = new ArrayList<>(listed);
        runIds.sort(Comparator.naturalOrder());
        for (long runId : runIds) {
            runs.add(SsTable.open(directory.resolve("run-" + runId + ".sst")));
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

}