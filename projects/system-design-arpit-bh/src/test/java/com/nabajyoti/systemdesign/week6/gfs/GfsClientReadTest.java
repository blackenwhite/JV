package com.nabajyoti.systemdesign.week6.gfs;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GfsClientReadTest {

    @Test
    // a read that stays inside one chunk returns exactly that chunk's bytes
    void readWithinChunk() {
        GfsClient client = setup();
        byte[] result = client.read("f.txt", 0, 4);
        assertArrayEquals(new byte[] {1, 2, 3, 4}, result);
    }

    @Test
    // a read that starts in one chunk and ends in the next returns contiguous bytes
    void readAcrossChunkBoundary() {
        GfsClient client = setup();
        byte[] result = client.read("f.txt", 2, 6);
        assertArrayEquals(new byte[] {3, 4, 5, 6, 7, 8}, result);
    }

    private GfsClient setup() {
        ChunkSplitter splitter = new ChunkSplitter(4);
        byte[] file = {1, 2, 3, 4, 5, 6, 7, 8, 9};
        List<byte[]> chunks = splitter.split(file);

        Master master = new Master();
        List<Long> handles = List.of(100L, 101L, 102L);
        master.recordFile("f.txt", handles);

        ChunkServer server = new ChunkServer();
        Map<Integer, ChunkServer> servers = Map.of(0, server);
        for (int i = 0; i < chunks.size(); i++) {
            master.recordLocations(handles.get(i), List.of(0));
            server.put(handles.get(i), chunks.get(i));
        }

        return new GfsClient(master, servers, 4);
    }
}