package com.nabajyoti.systemdesign.week6.gfs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ChunkSplitterTest {

    @Test
    void nineBytesWithChunkSizeFourMakeThreeChunks() {
        ChunkSplitter splitter = new ChunkSplitter(4);
        byte[] file = {1, 2, 3, 4, 5, 6, 7, 8, 9};
        List<byte[]> chunks = splitter.split(file);

        assertEquals(3, chunks.size());
        assertEquals(4, chunks.get(0).length);
        assertEquals(4, chunks.get(1).length);
        assertEquals(1, chunks.get(2).length);
        assertEquals(9, chunks.get(2)[0]);
    }

    @Test
    void eightBytesWithChunkSizeFourMakeTwoChunks() {
        ChunkSplitter splitter = new ChunkSplitter(4);
        byte[] file = {1, 2, 3, 4, 5, 6, 7, 8};
        List<byte[]> chunks = splitter.split(file);

        assertEquals(2, chunks.size());
        assertEquals(4, chunks.get(0).length);
        assertEquals(4, chunks.get(1).length);
    }

    @Test
    void emptyFileHasNoChunks() {
        ChunkSplitter splitter = new ChunkSplitter(4);
        List<byte[]> chunks = splitter.split(new byte[0]);
        assertTrue(chunks.isEmpty());
    }

    @Test
    void threeBytesWithChunkSizeEightMakeOneChunk() {
        ChunkSplitter splitter = new ChunkSplitter(8);
        byte[] file = {1, 2, 3};
        List<byte[]> chunks = splitter.split(file);

        assertEquals(1, chunks.size());
        assertEquals(3, chunks.get(0).length);
    }

    @Test
    void chunkSizeBelowOneThrowsFromConstructor() {
        assertThrows(IllegalArgumentException.class, () -> new ChunkSplitter(0));
        assertThrows(IllegalArgumentException.class, () -> new ChunkSplitter(-1));
    }
}