package com.nabajyoti.systemdesign.week6.lsm;

import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentSkipListMap;

public final class Memtable {

    private final ConcurrentSkipListMap<Integer, Entry> entries = new ConcurrentSkipListMap<>();

    public void put(int key, int value) {
        entries.put(key, new Entry.Value(value));
    }

    public void delete(int key) {
        entries.put(key, new Entry.Tombstone());
    }

    public Optional<Integer> get(int key) {
        return switch (entries.get(key)) {
            case null -> Optional.empty();
            case Entry.Tombstone ignored -> Optional.empty();
            case Entry.Value live -> Optional.of(live.value());
        };
    }

    public NavigableMap<Integer, Integer> range(int lo, int hi) {
        if (lo > hi) {
            throw new IllegalArgumentException("lo > hi");
        }
        TreeMap<Integer, Integer> live = new TreeMap<>();
        for (var entry : entries.subMap(lo, hi).entrySet()) {
            if (entry.getValue() instanceof Entry.Value liveValue) {
                live.put(entry.getKey(), liveValue.value());
            }
        }
        return live;
    }

    public Optional<Entry> entry(int key) {
        return Optional.ofNullable(entries.get(key));
    }

    public NavigableMap<Integer, Entry> snapshot() {
        return new TreeMap<>(entries);
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int size() {
        return entries.size();
    }

    public void clear() {
        entries.clear();
    }
}