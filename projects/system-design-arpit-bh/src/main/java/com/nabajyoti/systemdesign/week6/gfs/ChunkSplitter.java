package com.nabajyoti.systemdesign.week6.gfs;

import java.util.ArrayList;
import java.util.List;

public final class ChunkSplitter {
    private final int chunkSize;

    public ChunkSplitter(int chunkSize) {
        if (chunkSize < 1) {
            throw new IllegalArgumentException("chunkSize must be >= 1, was " + chunkSize);
        }
        this.chunkSize = chunkSize;
    }

    public List<byte[]> split(byte[] file) {
        List<byte[]> chunks = new ArrayList<>();
        for(int offset = 0; offset < file.length; offset+=chunkSize) {
            int end = Math.min(offset + chunkSize, file.length);
            byte[] chunk = new byte[end - offset];
            System.arraycopy(file, offset, chunk, 0, chunk.length);
            chunks.add(chunk);
        }
        return chunks;
    }
}