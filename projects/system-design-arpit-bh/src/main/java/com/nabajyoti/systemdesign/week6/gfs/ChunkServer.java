package com.nabajyoti.systemdesign.week6.gfs;

import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;

public final class ChunkServer {

    private final Map<Long, byte[]> chunks = new HashMap<>();

    public void put(long handle, byte[] data) {
        chunks.put(handle, data.clone());
    }

    public byte[] get(long handle) {
        byte[] data = chunks.get(handle);
        if(data == null) {
            throw new NoSuchElementException("chunk not found: "+ handle);
        }
        return data.clone();
    }
}