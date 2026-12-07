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
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LsmStore implements Closeable {

    private static final ConcurrentHashMap<Path, Object> DIRECTORY_LOCKS = new ConcurrentHashMap<>();

    private final Path directory;
    private volatile Memtable active = new Memtable();
    private volatile Memtable frozen;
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
    private static final long WAL_GROUP_WINDOW_NANOS = 2_000_000L;
    private final Object writeLock = new Object();
    private SyncGroup openGroup;
    private boolean holdNextForce;
    private int callsWaiting;
    private int forcesStarted;
    private final Object flushIo = new Object();
    private final Object flushGate = new Object();
    private Thread flusher;
    private boolean flushPending;
    private boolean closing;
    private boolean holdFlush;
    private boolean failNextFlush;
    private int failedFlushCount;

    private CommitLog.Seal frozenSeal;
    private boolean sealRequested;

    private LsmStore(Path directory) {
        this.directory = directory;
    }

    public static LsmStore open(Path directory) throws IOException {
        Files.createDirectories(directory);
        LsmStore store = new LsmStore(directory);
        try {
            synchronized (store.directoryLock()) {
                store.recover();
                store.log = CommitLog.open(directory, store.manifest.walFloor());
                store.log.replayInto(store.active);
            }
            store.startFlusher();
            return store;
        } catch (IOException | RuntimeException error) {
            store.closeQuietly();
            throw error;
        }
    }

    public void put(int key, int value) throws IOException {
        acknowledge(key, new Entry.Value(value));
    }

    public void delete(int key) throws IOException {
        acknowledge(key, new Entry.Tombstone());
    }

    private void acknowledge(int key, Entry entry) throws IOException {
        SyncGroup group;
        boolean leader;
        synchronized (writeLock) {
            ensureOpen();
            while (sealRequested
                    || (active.size() >= MEMTABLE_RECORD_LIMIT
                    && (frozen != null || flushPending))) {
                try {
                    writeLock.wait();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", interrupted);
                }
                ensureOpen();
            }

            CommitLog.WalPosition end = log.append(key, entry);
            leader = false;
            if (openGroup == null) {
                openGroup = new SyncGroup();
                leader = true;
                if (holdNextForce) {
                    forcesStarted++;
                    openGroup.forceCounted = true;
                }
            }
            openGroup.records.add(new PendingWrite(key, entry));
            openGroup.end = end;
            group = openGroup;
            callsWaiting++;
        }
        try {
            if (leader) {
                finishGroup(group);
            }
            awaitApplied(group);
        } finally {
            synchronized (writeLock) {
                callsWaiting--;
            }
        }
    }

    // TODO: Need to refactor as the code does not clearly tell what the function is doing
    private void finishGroup(SyncGroup group) {
        synchronized (writeLock) {
            try {
                if (group.forceCounted) { // test path: Refactor if possible TODO
                    while (holdNextForce) {
                        writeLock.wait();
                    }
                } else {
                    awaitGroupWindow(group);
                    forcesStarted++; // only tests use this TODO
                }
                group.closed = true;
                if (openGroup == group) {
                    openGroup = null;
                }
                CommitLog.WalPosition end = group.end;
                List<PendingWrite> batch = List.copyOf(group.records);
                log.forceThrough(end);
                for (PendingWrite pending : batch) {
                    apply(pending);
                }
                if (active.size() >= MEMTABLE_RECORD_LIMIT) {
                    flushPending = true;
                }
                group.applied = true;
                writeLock.notifyAll();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                markFailed(group, new IOException("interrupted", interrupted));
            } catch (IOException | RuntimeException failure) {
                markFailed(group, failure);
            }
        }
    }

    private CommitLog.Seal freezeActiveLocked() throws IOException {
        sealRequested = true;
        writeLock.notifyAll();
        try {
            while (openGroup != null) {
                try {
                    writeLock.wait();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", interrupted);
                }
            }

            CommitLog.Seal seal = log.sealCurrent();
            frozen = active;
            frozenSeal = seal;
            active = new Memtable();
            flushPending = false;
            return seal;
        } finally {
            sealRequested = false;
            writeLock.notifyAll();
        }
    }

    private void awaitGroupWindow(SyncGroup group) throws InterruptedException {
        long deadline = group.openedAtNanos + WAL_GROUP_WINDOW_NANOS;
        while (true) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                return;
            }
            long millis = remaining / 1_000_000L;
            int nanos = (int) (remaining % 1_000_000L);
            if (millis == 0 && nanos == 0) {
                return;
            }
            writeLock.wait(millis, nanos);
        }
    }

    private void awaitApplied(SyncGroup group) throws IOException {
        synchronized (writeLock) {
            while (!group.applied && group.failure == null) {
                try {
                    writeLock.wait();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", interrupted);
                }
            }
            if (group.failure instanceof IOException io) {
                throw io;
            }
            if (group.failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (group.failure != null) {
                throw new IOException(group.failure);
            }
        }
    }

    private void markFailed(SyncGroup group, Exception failure) {
        group.closed = true;
        if (openGroup == group) {
            openGroup = null;
        }
        group.failure = failure;
        writeLock.notifyAll();
    }

    private void apply(PendingWrite pending) {
        switch (pending.entry()) {
            case Entry.Value value -> active.put(pending.key(), value.value());
            case Entry.Tombstone ignored -> active.delete(pending.key());
        }
    }

    // These methods are only for tests.
    void failNextWalAppend() {
        log.failNextAppend();
    }

    void failNextWalForce() {
        log.failNextForce();
    }

    void failNextWalSeal() {
        log.failNextSeal();
    }

    void holdNextWalForce() {
        synchronized (writeLock) {
            holdNextForce = true;
            forcesStarted = 0;
        }
    }

    void releaseWalForce() {
        synchronized (writeLock) {
            holdNextForce = false;
            writeLock.notifyAll();
        }
    }

    int callsWaitingForWalForce() {
        synchronized (writeLock) {
            return callsWaiting;
        }
    }

    int walForcesStarted() {
        synchronized (writeLock) {
            return forcesStarted;
        }
    }

    void holdNextFlush() {
        synchronized (flushGate) {
            holdFlush = true;
        }
    }

    void releaseFlush() {
        synchronized (flushGate) {
            holdFlush = false;
            flushGate.notifyAll();
        }
    }

    void failNextFlush() {
        synchronized (flushGate) {
            failNextFlush = true;
        }
    }

    int failedFlushes() {
        synchronized (flushGate) {
            return failedFlushCount;
        }
    }

    public Optional<Integer> get(int key) throws IOException {
        ensureOpen();
        lastGetRunsProbed = 0;
        lastGetDiskReads = 0;
        Memtable current = active;
        Optional<Entry> inMemtable = current.entry(key);
        if (inMemtable.isPresent()) {
            return visible(inMemtable.get());
        }
        Memtable iced = frozen;
        if (iced != null) {
            Optional<Entry> inFrozen = iced.entry(key);
            if (inFrozen.isPresent()) {
                return visible(inFrozen.get());
            }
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
            if (flusher != null) {
                synchronized (writeLock) {
                    closing = true;
                    writeLock.notifyAll();
                }
                try {
                    flusher.join();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", interrupted);
                }
            }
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
        Memtable current = active;
        Memtable iced = frozen;
        newest.putAll(current.snapshot().subMap(lo, hi));
        if (iced != null) {
            for (var record : iced.snapshot().subMap(lo, hi).entrySet()) {
                newest.putIfAbsent(record.getKey(), record.getValue());
            }
        }
        for (SsTable run : runs.values()) {
            for (var record : run.entriesInRange(lo, hi).entrySet()) {
                newest.putIfAbsent(record.getKey(), record.getValue());
            }
        }
        TreeMap<Integer, Integer> live = new TreeMap<>();
        for (var record : newest.entrySet()) {
            if (record.getValue() instanceof Entry.Value(int value1)) {
                live.put(record.getKey(), value1);
            }
        }
        return live;
    }

    private static Optional<Integer> visible(Entry entry) {
        return switch (entry) {
            case Entry.Tombstone ignored -> Optional.empty();
            case Entry.Value live -> Optional.of(live.value());
        };
    }

//    used by recovery tests to inject a crash

    public void flush() throws IOException {
        flush(FlushCrashPoint.NEVER);
    }


    public void flush(FlushCrashPoint crashAt) throws IOException {
        ensureOpen();
        while (true) {
            awaitFrozenCleared();
            synchronized (flushIo) {
                Memtable toFlush;
                CommitLog.Seal seal;
                synchronized (writeLock) {
                    if (frozen != null) {
                        toFlush = null;
                        seal = null;
                    } else if (active.isEmpty()) {
                        return;
                    } else {
                        seal = freezeActiveLocked();
                        toFlush = frozen;
                    }
                }
                if (toFlush == null) {
                    continue;
                }
                publishCallerFlush(toFlush, seal, crashAt);
                return;
            }
        }
    }

    private void writeRun(
            NavigableMap<Integer, Entry> records,
            CommitLog.Seal seal,
            FlushCrashPoint crashAt) throws IOException {
        lastFlushBytesWritten = 0;
        if (records.isEmpty()) {
            return;
        }
        Long supersededRunId = manifest.runIdAt(FLUSH_LEVEL).orElse(null);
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

        Manifest nextManifest =
                manifest.withRun(FLUSH_LEVEL, id).withWalFloor(seal.generation());
        Manifest.write(directory, nextManifest);
        manifest = nextManifest;
        crashIf(crashAt, FlushCrashPoint.AFTER_RENAME);

        SsTable stale = runs.put(FLUSH_LEVEL, SsTable.open(sst));
        if (stale != null) {
            stale.close();
        }
        if (supersededRunId != null) {
            Files.deleteIfExists(directory.resolve("run-" + supersededRunId + ".sst"));
        }
        crashIf(crashAt, FlushCrashPoint.AFTER_ADD_RUN);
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
            Manifest.write(directory, manifest);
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
        return active.size();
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

    private static final class SyncGroup {
        private final long openedAtNanos = System.nanoTime();
        private final List<PendingWrite> records = new ArrayList<>();
        private CommitLog.WalPosition end;
        private boolean closed;
        private boolean applied;
        private boolean forceCounted;
        private Exception failure;
    }

    private record PendingWrite(int key, Entry entry) {
    }

    private void startFlusher() {
        flusher = new Thread(this::runFlusher, "lsm-flush");
        flusher.setDaemon(true);
        flusher.start();
    }

    private void runFlusher() {
        while (true) {
            Memtable toFlush;
            CommitLog.Seal seal;
            try {
                synchronized (writeLock) {
                    while (!closing && !(frozen == null && flushPending)) {
                        writeLock.wait();
                    }
                    if (closing && !(frozen == null && flushPending)) {
                        return;
                    }
                    seal = freezeActiveLocked();
                    toFlush = frozen;
                }
                publishFrozen(toFlush, seal);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException failure) {
                try {
                    Thread.sleep(10);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
                continue;
            }
            synchronized (writeLock) {
                if (closing && !(frozen == null && flushPending)) {
                    return;
                }
            }
        }
    }

    private void publishFrozen(Memtable toFlush, CommitLog.Seal seal)
            throws IOException, InterruptedException {
        while (true) {
            awaitFlushGate();
            synchronized (flushIo) {
                synchronized (directoryLock()) {
                    Manifest published = manifest;
                    IOException failure = null;
                    try {
                        writeRun(toFlush.snapshot(), seal, FlushCrashPoint.NEVER);
                    } catch (IOException e) {
                        failure = e;
                    }
                    if (failure != null && manifest == published) {
                        continue;
                    }
                    finishFrozen(toFlush, seal);
                    return;
                }
            }
        }
    }

    private void publishCallerFlush(
            Memtable toFlush, CommitLog.Seal seal, FlushCrashPoint crashAt) throws IOException {
        synchronized (directoryLock()) {
            Manifest published = manifest;
            RuntimeException crash = null;
            IOException failure = null;
            try {
                writeRun(toFlush.snapshot(), seal, crashAt);
            } catch (InjectedFlushCrash injected) {
                crash = injected;
            } catch (IOException e) {
                failure = e;
            }
            if ((crash != null || failure != null) && manifest == published) {
                restoreFrozen(toFlush);
                if (crash != null) {
                    throw crash;
                }
                throw failure;
            }
            finishFrozen(toFlush, seal);
            if (crash != null) {
                throw crash;
            }
            if (failure != null) {
                throw failure;
            }
        }
    }

    private void finishFrozen(Memtable toFlush, CommitLog.Seal seal) throws IOException {
        synchronized (writeLock) {
            try {
                log.retire(seal);
            } finally {
                if (frozen == toFlush) {
                    frozen = null;
                    frozenSeal = null;
                }
                if (active.size() >= MEMTABLE_RECORD_LIMIT) {
                    flushPending = true;
                }
                writeLock.notifyAll();
            }
        }
    }

    private void restoreFrozen(Memtable toFlush) {
        synchronized (writeLock) {
            if (frozen == toFlush) {
                overlay(toFlush, active);
                active = toFlush;
                frozen = null;
                frozenSeal = null;
            }
            writeLock.notifyAll();
        }
    }

    private static void overlay(Memtable base, Memtable newer) {
        for (var record : newer.snapshot().entrySet()) {
            switch (record.getValue()) {
                case Entry.Value value -> base.put(record.getKey(), value.value());
                case Entry.Tombstone ignored -> base.delete(record.getKey());
            }
        }
    }

    private void awaitFrozenCleared() throws IOException {
        synchronized (writeLock) {
            while (frozen != null) {
                try {
                    writeLock.wait();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", interrupted);
                }
            }
        }
    }

    private void awaitFlushGate() throws InterruptedException {
        synchronized (flushGate) {
            if (failNextFlush) {
                failNextFlush = false;
                failedFlushCount++;
                holdFlush = true;
            }
            while (holdFlush) {
                flushGate.wait();
            }
        }
    }

    private Object directoryLock() {
        return DIRECTORY_LOCKS.computeIfAbsent(directory.toAbsolutePath().normalize(), ignored -> new Object());
    }

}