package com.nabajyoti.systemdesign.week6.gfs;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import java.util.NoSuchElementException;

class ChunkServerTest {

    @Test
    // storing bytes under a handle returns the same bytes on read
    void storeAndReadBackSameBytes() {
        ChunkServer server = new ChunkServer();
        long handle = 42L;
        byte[] data = {1, 2, 3, 4, 5};
        server.put(handle, data);
        assertArrayEquals(data, server.get(handle));
    }

    @Test
    // reading a handle that was never stored throws NoSuchElementException
    void missingHandleThrows() {
        ChunkServer server = new ChunkServer();
        assertThrows(NoSuchElementException.class, () -> server.get(7L));
    }

    @Test
    // a second store to the same handle replaces the bytes
    void secondStoreReplacesBytes() {
        ChunkServer server = new ChunkServer();
        long handle = 42L;
        server.put(handle, new byte[]{1, 2, 3});
        server.put(handle, new byte[]{9, 9});
        assertArrayEquals(new byte[]{9, 9}, server.get(handle));
    }
}