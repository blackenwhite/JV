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

    @Test
    void allEntriesReturnsEveryRecordIncludingMaxValue() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        records.put(Integer.MIN_VALUE, new Entry.Value(1));
        records.put(Integer.MAX_VALUE, new Entry.Value(2));
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            assertEquals(records, table.allEntries());
        }
    }

    @Test
    void allEntriesIsEmptyForAnEmptyRun() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            assertTrue(table.allEntries().isEmpty());
        }
    }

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

    @Test
    void writeThenGetWorksAcrossPageBoundaries() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        int count = RecordFormat.PAGE_RECORDS + 45; // 500 records → 2 pages
        for (int i = 0; i < count; i++) {
            records.put(i, new Entry.Value(i * 10));
        }
        SsTable.write(path, records);

        long expected = (long) count * RecordFormat.RECORD_BYTES + RecordFormat.FOOTER_BYTES;
        assertEquals(expected, Files.size(path));

        try (SsTable table = SsTable.open(path)) {
            assertEquals(count, table.recordCount());
            assertEquals(Optional.of(new Entry.Value(0)), table.get(0));
            assertEquals(Optional.of(new Entry.Value(4540)), table.get(454));
            assertEquals(Optional.of(new Entry.Value(4550)), table.get(455));
            assertEquals(Optional.of(new Entry.Value((count - 1) * 10)), table.get(count - 1));
            assertTrue(table.get(count).isEmpty());
        }
    }

    // Empty SST has no pages, so the fence index is empty.
    @Test
    void openBuildsEmptyFencesForEmptyFile() throws Exception {
        Path path = directory.resolve("run.sst");
        SsTable.write(path, new TreeMap<>());

        try (SsTable table = SsTable.open(path)) {
            assertEquals(0, table.fenceIndex().pageCount());
        }
    }

    // One partial page → one fence whose first key is the first record key.
    @Test
    void openBuildsOneFenceForASinglePage() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        records.put(10, new Entry.Value(1));
        records.put(20, new Entry.Value(2));
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            assertEquals(1, table.fenceIndex().pageCount());
            assertEquals(10, table.fenceIndex().firstKey(0));
        }
    }

    // Multi-page SST: fences are the first key of each page (indexes 0, 455, 910, ...).
    @Test
    void openBuildsFencesAtEachPageStart() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        int count = RecordFormat.PAGE_RECORDS * 2 + 10; // 3 pages
        for (int i = 0; i < count; i++) {
            records.put(i, new Entry.Value(i));
        }
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            FenceIndex fences = table.fenceIndex();
            assertEquals(3, fences.pageCount());
            assertEquals(0, fences.firstKey(0));
            assertEquals(455, fences.firstKey(1));
            assertEquals(910, fences.firstKey(2));
            assertEquals(0, fences.pageFor(454));
            assertEquals(1, fences.pageFor(455));
            assertEquals(2, fences.pageFor(910));
        }
    }


    // get finds keys at page edges (0, 454, 455, 910, last) and misses just outside the file.
    @Test
    void getFindsPageBoundaryKeys() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        int count = RecordFormat.PAGE_RECORDS * 2 + 10; // 920 records, 3 pages
        for (int i = 0; i < count; i++) {
            records.put(i, new Entry.Value(i * 10));
        }
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            assertEquals(Optional.of(new Entry.Value(0)), table.get(0));
            assertEquals(Optional.of(new Entry.Value(4540)), table.get(454));
            assertEquals(Optional.of(new Entry.Value(4550)), table.get(455));
            assertEquals(Optional.of(new Entry.Value(9100)), table.get(910));
            assertEquals(Optional.of(new Entry.Value((count - 1) * 10)), table.get(count - 1));
            assertTrue(table.get(-1).isEmpty());
            assertTrue(table.get(count).isEmpty());
        }
    }

    // get still returns a tombstone when that key sits on a page start.
    @Test
    void getReturnsTombstoneAtPageBoundary() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        int count = RecordFormat.PAGE_RECORDS + 1; // 456 records: last of page 0 + first of page 1
        for (int i = 0; i < count; i++) {
            records.put(i, new Entry.Value(i));
        }
        records.put(455, new Entry.Tombstone());
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            assertInstanceOf(Entry.Tombstone.class, table.get(455).orElseThrow());
            assertEquals(Optional.of(new Entry.Value(454)), table.get(454));
        }
    }

    // Range starting on the last key of a page continues into the next page.
    @Test
    void rangeStartsOnLastKeyOfAPageAndCrossesIntoTheNextPage() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        int count = RecordFormat.PAGE_RECORDS + 45;
        for (int i = 0; i < count; i++) {
            records.put(i, new Entry.Value(i));
        }
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            NavigableMap<Integer, Entry> range = table.entriesInRange(454, 457);
            assertEquals(3, range.size());
            assertEquals(new Entry.Value(454), range.get(454));
            assertEquals(new Entry.Value(455), range.get(455));
            assertEquals(new Entry.Value(456), range.get(456));
        }
    }

    // Range starting on the first key of a page includes that key and later keys before hi.
    @Test
    void rangeStartsOnFirstKeyOfAPage() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        int count = RecordFormat.PAGE_RECORDS + 45;
        for (int i = 0; i < count; i++) {
            records.put(i, new Entry.Value(i));
        }
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            NavigableMap<Integer, Entry> range = table.entriesInRange(455, 458);
            assertEquals(3, range.size());
            assertEquals(new Entry.Value(455), range.get(455));
            assertEquals(new Entry.Value(456), range.get(456));
            assertEquals(new Entry.Value(457), range.get(457));
            assertFalse(range.containsKey(454));
        }
    }

    // Range still keeps a tombstone when that key sits on a page start.
    @Test
    void rangeKeepsTombstoneOnPageBoundary() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        int count = RecordFormat.PAGE_RECORDS + 1;
        for (int i = 0; i < count; i++) {
            records.put(i, new Entry.Value(i));
        }
        records.put(455, new Entry.Tombstone());
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            NavigableMap<Integer, Entry> range = table.entriesInRange(454, 456);
            assertEquals(2, range.size());
            assertEquals(new Entry.Value(454), range.get(454));
            assertInstanceOf(Entry.Tombstone.class, range.get(455));
        }
    }

    // Half-open [lo, hi) is empty when lo equals hi, even if that key exists.
    @Test
    void rangeIsEmptyWhenLoEqualsHi() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        records.put(10, new Entry.Value(1));
        records.put(20, new Entry.Value(2));
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            assertTrue(table.entriesInRange(10, 10).isEmpty());
        }
    }

    // I4: the filter must never say "no" to a key the run holds, tombstones included.
    @Test
    void mightContainIsTrueForEveryStoredKeyIncludingTombstones() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        for (int i = 0; i < RecordFormat.PAGE_RECORDS * 2; i++) {
            records.put(i, new Entry.Value(i));
        }
        records.put(100, new Entry.Tombstone());
        SsTable.write(path, records);

        try (SsTable table = SsTable.open(path)) {
            for (int key : records.keySet()) {
                assertTrue(table.mightContain(key), "the filter hid stored key " + key);
            }
        }
    }

    // A filter that answers "maybe" to everything saves nothing, so it must reject nearly every absent key.
    @Test
    void mightContainRejectsAlmostEveryAbsentKey() throws Exception {
        Path path = directory.resolve("run.sst");
        TreeMap<Integer, Entry> records = new TreeMap<>();
        for (int i = 0; i < 1000; i++) {
            records.put(i, new Entry.Value(i));
        }
        SsTable.write(path, records);

        int accepted = 0;
        try (SsTable table = SsTable.open(path)) {
            for (int key = 1_000_000; key < 1_001_000; key++) {
                if (table.mightContain(key)) {
                    accepted++;
                }
            }
        }
        assertTrue(accepted <= 20, "the filter accepted " + accepted + " of 1000 absent keys");
    }

    // An empty run holds no keys, so its filter rejects everything.
    @Test
    void mightContainIsFalseForEveryKeyOfAnEmptyRun() throws Exception {
        Path path = directory.resolve("run.sst");
        SsTable.write(path, new TreeMap<>());

        try (SsTable table = SsTable.open(path)) {
            assertFalse(table.mightContain(0));
            assertFalse(table.mightContain(Integer.MAX_VALUE));
        }
    }
}