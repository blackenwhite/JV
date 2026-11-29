package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

class SsTableTest {

    @TempDir
    Path directory;

    // Writes one record to disk and checks that reading it back gives the same value.
    @Test
    void writeThenGetReturnsTheValue() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        records.put(1, new Entry.Value(10));
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            assertEquals(Optional.of(new Entry.Value(10)), table.get(1));
        }
    }

    // Looking up a key that was never written returns an empty result.
    @Test
    void getIsEmptyWhenTheKeyIsAbsent() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        records.put(1, new Entry.Value(10));
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            assertTrue(table.get(2).isEmpty());
        }
    }

    // Deleted keys (tombstones) are saved to the file and read back as tombstones.
    @Test
    void writeKeepsTombstones() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        records.put(1, new Entry.Tombstone());
        records.put(2, new Entry.Value(20));
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            assertEquals(2, table.recordCount());
            assertInstanceOf(Entry.Tombstone.class, table.get(1).orElseThrow());
            assertEquals(Optional.of(new Entry.Value(20)), table.get(2));
        }
    }

    // The file size equals the number of records times the record size, plus the footer.
    @Test
    void fileLengthIsRecordsPlusFooter() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        records.put(1, new Entry.Value(10));
        records.put(2, new Entry.Tombstone());
        records.put(3, new Entry.Value(30));
        SsTable.write(path, records);

        long expected = 3L * RecordFormat.RECORD_BYTES + RecordFormat.FOOTER_BYTES;
        assertEquals(expected, Files.size(path));
    }

    // Lookups work for negative keys and for the smallest and largest int values.
    @Test
    void binarySearchFindsNegativeAndExtremeKeys() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        records.put(Integer.MIN_VALUE, new Entry.Value(1));
        records.put(-1, new Entry.Value(2));
        records.put(0, new Entry.Value(3));
        records.put(1, new Entry.Value(4));
        records.put(Integer.MAX_VALUE, new Entry.Value(Integer.MIN_VALUE));
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            assertEquals(Optional.of(new Entry.Value(1)), table.get(Integer.MIN_VALUE));
            assertEquals(Optional.of(new Entry.Value(2)), table.get(-1));
            assertEquals(Optional.of(new Entry.Value(3)), table.get(0));
            assertEquals(Optional.of(new Entry.Value(4)), table.get(1));
            assertEquals(Optional.of(new Entry.Value(Integer.MIN_VALUE)), table.get(Integer.MAX_VALUE));
            assertTrue(table.get(2).isEmpty());
        }
    }

    // Writing an empty map produces a file with only the footer and no records.
    @Test
    void emptyMapWritesOnlyTheFooter() throws Exception {
        Path path = directory.resolve("run.sst");
        SsTable.write(path, new TreeMap<>());

        assertEquals(RecordFormat.FOOTER_BYTES, Files.size(path));
        try (SsTable table = SsTable.open(path)) {
            assertEquals(0, table.recordCount());
            assertTrue(table.get(0).isEmpty());
        }
    }

    @Test
    void entriesInRangeKeepsTombstones() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        records.put(1, new Entry.Tombstone());
        records.put(2, new Entry.Value(20));
        records.put(3, new Entry.Value(30));
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            NavigableMap<Integer, Entry> range = table.entriesInRange(1, 3);
            assertInstanceOf(Entry.Tombstone.class, range.get(1));
            assertEquals(new Entry.Value(20), range.get(2));
            assertEquals(2, range.size());
        }
    }

    @Test
    void entriesInRangeThrowsWhenLoIsGreaterThanHi() throws Exception {
        Path path = directory.resolve("run.sst");
        SsTable.write(path, new TreeMap<>());

        try (SsTable table = SsTable.open(path)) {
            assertThrows(IllegalArgumentException.class, () -> table.entriesInRange(3, 1));
        }
    }
}