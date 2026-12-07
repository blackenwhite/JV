package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}