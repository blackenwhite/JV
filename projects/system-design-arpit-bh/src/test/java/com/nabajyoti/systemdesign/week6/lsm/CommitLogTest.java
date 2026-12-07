package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommitLogTest {

    @TempDir
    Path directory;

    // Verifies sealing creates WAL.0 and leaves a fresh WAL ready for new appends.
    @Test
    void sealCurrentRotatesTheLiveWal() throws Exception {
        try (CommitLog log = CommitLog.open(directory)) {
            log.append(1, new Entry.Value(10));

            CommitLog.Seal seal = log.sealCurrent();

            Path sealedWal = directory.resolve("WAL.0");
            Path liveWal = directory.resolve(CommitLog.FILE_NAME);
            assertEquals(0, seal.generation());
            assertEquals(RecordFormat.RECORD_BYTES, Files.size(sealedWal));
            assertEquals(0, Files.size(liveWal));

            log.append(2, new Entry.Value(20));

            assertEquals(RecordFormat.RECORD_BYTES, Files.size(sealedWal));
            assertEquals(RecordFormat.RECORD_BYTES, Files.size(liveWal));
        }
    }

    // Verifies reopening replays records from a sealed WAL generation.
    @Test
    void replayReadsRecordsFromSealedWal() throws Exception {
        try (CommitLog writer = CommitLog.open(directory)) {
            writer.append(1, new Entry.Value(10));
            writer.sealCurrent();
        }

        Memtable recovered = new Memtable();
        try (CommitLog reopened = CommitLog.open(directory)) {
            reopened.replayInto(recovered);
        }

        assertEquals(Optional.of(10), recovered.get(1));
    }

    // Verifies retiring a sealed WAL is safe to repeat and leaves the live WAL intact.
    @Test
    void retireIsIdempotentAndKeepsTheLiveWal() throws Exception {
        try (CommitLog log = CommitLog.open(directory)) {
            log.append(1, new Entry.Value(10));
            CommitLog.Seal seal = log.sealCurrent();

            log.retire(seal);
            log.retire(seal);

            assertFalse(Files.exists(directory.resolve("WAL.0")));
            assertTrue(Files.exists(directory.resolve(CommitLog.FILE_NAME)));
        }
    }
}