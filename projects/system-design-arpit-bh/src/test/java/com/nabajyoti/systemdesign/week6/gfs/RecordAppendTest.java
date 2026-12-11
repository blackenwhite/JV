package com.nabajyoti.systemdesign.week6.gfs;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RecordAppendTest {

    @Test
    // a record that fits in the bytes left in the current chunk is written at the current offset
    void appendFitsInCurrentChunk() {
        int chunkSize = 4;
        ChunkServer s1 = new ChunkServer();
        ChunkServer s2 = new ChunkServer();
        s1.put(100L, new byte[chunkSize]);
        s2.put(100L, new byte[chunkSize]);
        Map<Long, List<ChunkServer>> servers = Map.of(100L, List.of(s1, s2));
        Primary primary = new Primary(List.of(100L), servers, chunkSize);

        int[] range = primary.append(new byte[] {1, 2});
        assertEquals(0, range[0]);
        assertEquals(0, range[1]);
        assertArrayEquals(new byte[] {1, 2, 0, 0}, s1.get(100L));
        assertArrayEquals(new byte[] {1, 2, 0, 0}, s2.get(100L));
    }

    @Test
    // two appends in a row come back in order, each record intact
    void twoAppendsInOrder() {
        int chunkSize = 4;
        ChunkServer s1 = new ChunkServer();
        ChunkServer s2 = new ChunkServer();
        s1.put(100L, new byte[chunkSize]);
        s2.put(100L, new byte[chunkSize]);
        Map<Long, List<ChunkServer>> servers = Map.of(100L, List.of(s1, s2));
        Primary primary = new Primary(List.of(100L), servers, chunkSize);

        int[] first = primary.append(new byte[] {1, 2});
        int[] second = primary.append(new byte[] {3, 4});
        assertEquals(0, first[0]);
        assertEquals(0, first[1]);
        assertEquals(0, second[0]);
        assertEquals(2, second[1]);
        assertArrayEquals(new byte[] {1, 2, 3, 4}, s1.get(100L));
        assertArrayEquals(new byte[] {1, 2, 3, 4}, s2.get(100L));
    }

    @Test
    // a record that does not fit pads the current chunk and writes at the start of the next chunk
    void appendSpansToNextChunk() {
        int chunkSize = 4;
        ChunkServer s1 = new ChunkServer();
        ChunkServer s2 = new ChunkServer();
        ChunkServer s3 = new ChunkServer();
        ChunkServer s4 = new ChunkServer();
        s1.put(100L, new byte[chunkSize]);
        s2.put(100L, new byte[chunkSize]);
        s3.put(101L, new byte[chunkSize]);
        s4.put(101L, new byte[chunkSize]);
        Map<Long, List<ChunkServer>> servers = new HashMap<>();
        servers.put(100L, List.of(s1, s2));
        servers.put(101L, List.of(s3, s4));
        Primary primary = new Primary(List.of(100L, 101L), servers, chunkSize);

        int[] first = primary.append(new byte[] {1, 2, 3});
        int[] second = primary.append(new byte[] {7, 8});
        assertEquals(0, first[0]);
        assertEquals(0, first[1]);
        assertEquals(1, second[0]);
        assertEquals(0, second[1]);
        assertArrayEquals(new byte[] {1, 2, 3, 0}, s1.get(100L));
        assertArrayEquals(new byte[] {1, 2, 3, 0}, s2.get(100L));
        assertArrayEquals(new byte[] {7, 8, 0, 0}, s3.get(101L));
        assertArrayEquals(new byte[] {7, 8, 0, 0}, s4.get(101L));
    }

    @Test
    // a record longer than chunkSize is rejected
    void appendRejectsOversizedRecord() {
        int chunkSize = 4;
        ChunkServer s1 = new ChunkServer();
        ChunkServer s2 = new ChunkServer();
        s1.put(100L, new byte[chunkSize]);
        s2.put(100L, new byte[chunkSize]);
        Map<Long, List<ChunkServer>> servers = Map.of(100L, List.of(s1, s2));
        Primary primary = new Primary(List.of(100L), servers, chunkSize);

        assertThrows(IllegalArgumentException.class,
                      () -> primary.append(new byte[] {1, 2, 3, 4, 5}));
    }
}
