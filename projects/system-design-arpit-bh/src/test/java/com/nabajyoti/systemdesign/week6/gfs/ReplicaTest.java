package com.nabajyoti.systemdesign.week6.gfs;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReplicaTest {

    @Test
    // the master lists two chunkserver ids for one handle
    void masterListsTwoReplicas() {
        Master master = new Master();
        master.recordLocations(100L, List.of(1, 2));
        assertEquals(List.of(1, 2), master.locations(100L));
    }

    @Test
    // each listed chunkserver stores the same bytes and reads return them
    void sameBytesOnEachReplica() {
        Master master = new Master();
        master.recordLocations(100L, List.of(1, 2));

        ChunkServer server1 = new ChunkServer();
        ChunkServer server2 = new ChunkServer();
        Map<Integer, ChunkServer> servers = Map.of(1, server1, 2, server2);
        byte[] data = {7, 8, 9};
        server1.put(100L, data);
        server2.put(100L, data);

        assertArrayEquals(data, servers.get(1).get(100L));
        assertArrayEquals(data, servers.get(2).get(100L));
    }
}