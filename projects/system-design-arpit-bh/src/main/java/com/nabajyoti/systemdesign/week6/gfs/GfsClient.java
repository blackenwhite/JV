package com.nabajyoti.systemdesign.week6.gfs;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

public final class GfsClient {
    private final Master master;
    private final Map<Integer, ChunkServer> chunkServers;
    private final int chunkSize;

    public GfsClient(Master master, Map<Integer, ChunkServer> chunkServers, int chunkSize) {
        this.master = master;
        this.chunkServers = chunkServers;
        this.chunkSize = chunkSize;
    }

    public byte[] read(String fileName, int offset, int length) {
        List<Long> handles = master.chunkHandles(fileName);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int remaining = length;
        int chunkIndex = offset / chunkSize;
        int pos = offset;
        while (remaining > 0 && chunkIndex < handles.size()) {
            long handle = handles.get(chunkIndex);
            int serverId = master.locations(handle).get(0);
            byte[] chunk = chunkServers.get(serverId).get(handle);
            int startInChunk = pos % chunkSize;
            int toRead = Math.min(remaining, chunk.length - startInChunk);
            out.write(chunk, startInChunk, toRead);
            remaining -= toRead;
            pos += toRead;
            chunkIndex++;
        }
        return out.toByteArray();
    }
}