package com.nabajyoti.systemdesign.week6.lsm;

import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.*;

public final class LsmStore implements Closeable {

    private final Path directory;
    private final Memtable memtable = new Memtable();
    private final List<SsTable> runs = new ArrayList<>();
    private long nextRunId = 1;

    private LsmStore (Path directory) {
        this.directory = directory;
    }

    public static LsmStore open(Path directory) throws IOException {
        Files.createDirectories(directory);
        return new LsmStore(directory);
    }

    public void put(int key, int value) {
        memtable.put(key, value);
    }

    public void delete(int key) {
        memtable.delete(key);
    }

    public Optional<Integer> get(int key) throws IOException {
        Optional<Entry> inMemtable = memtable.entry(key);
        if(inMemtable.isPresent()) {
            return visible(inMemtable.get());
        }

        for(int i=runs.size()-1; i>=0;i--) {
            Optional<Entry> inRun = runs.get(i).get(key);
            if(inRun.isPresent()) {
                return visible(inRun.get());
            }
        }
        return Optional.empty();

    }

    public void flush() throws IOException {
        if(memtable.isEmpty()) {
            return;
        }
        long id = nextRunId;
        Path tmp = directory.resolve("run-" + id + ".sst.tmp");
        Path sst = directory.resolve("run-" + id + ".sst");
        SsTable.write(tmp, memtable.snapshot());

        try(FileChannel channel = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
            channel.force(true);
        }

        Files.move(tmp, sst, StandardCopyOption.ATOMIC_MOVE);
        runs.add(SsTable.open(sst));
        memtable.clear();
        nextRunId++;
    }

    @Override
    public void close() throws IOException {
        IOException failure = null;
        for (SsTable run: runs) {
            try {
                run.close();
            } catch (IOException e) {
                if(failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }

        runs.clear();
        if(failure != null) {
            throw failure;
        }
    }

    public NavigableMap<Integer, Integer> range(int lo, int hi) throws IOException {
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
}