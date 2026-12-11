package com.nabajyoti.systemdesign.week6.gfs;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PrimaryWriteTest {

    @Test
    // a write through the primary is applied at the offset on the primary and every replica
    void writeUpdatesPrimaryAndReplicas() {
        ChunkServer primary = new ChunkServer();
        ChunkServer replica = new ChunkServer();
        Map<Long, List<ChunkServer>> servers = new HashMap<>();
        servers.put(100L, List.of(primary, replica));
        Primary p = new Primary(List.of(100L), servers, 4);

        primary.put(100L, new byte[] {0, 0, 0, 0, 0});
        replica.put(100L, new byte[] {0, 0, 0, 0, 0});

        p.write(100L, 1, new byte[] {9, 9});

        assertArrayEquals(new byte[] {0, 9, 9, 0, 0}, primary.get(100L));
        assertArrayEquals(new byte[] {0, 9, 9, 0, 0}, replica.get(100L));
    }

    @Test
    // a write past the end of the chunk grows the chunk on both replicas
    void writeGrowsChunkOnBothReplicas() {
        ChunkServer primary = new ChunkServer();
        ChunkServer replica = new ChunkServer();
        Map<Long, List<ChunkServer>> servers = new HashMap<>();
        servers.put(100L, List.of(primary, replica));
        Primary p = new Primary(List.of(100L), servers, 4);

        primary.put(100L, new byte[] {0, 0, 0});
        replica.put(100L, new byte[] {0, 0, 0});

        p.write(100L, 2, new byte[] {9, 9});

        assertArrayEquals(new byte[] {0, 0, 9, 9}, primary.get(100L));
        assertArrayEquals(new byte[] {0, 0, 9, 9}, replica.get(100L));
    }
}
