package com.nabajyoti.systemdesign.week6.gfs;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class Primary {
    private final int chunkSize;
    private final List<Long> handles;
    private final Map<Long, List<ChunkServer>> serversByHandle;
    private int currentChunkIndex;
    private int currentOffset;

    public Primary(List<Long> handles,
                   Map<Long, List<ChunkServer>> serversByHandle,
                   int chunkSize) {
        this.handles = new ArrayList<>(handles);
        this.serversByHandle = new HashMap<>(serversByHandle);
        this.chunkSize = chunkSize;
        this.currentChunkIndex = 0;
        this.currentOffset = 0;
    }

    public void write(long handle, int offset, byte[] data) {
        List<ChunkServer> servers = serversByHandle.get(handle);
        apply(servers, handle, offset, data);
    }

    public int[] append(byte[] record) {
        if (record.length > chunkSize) {
            throw new IllegalArgumentException("record longer than chunkSize: "
                                               + record.length + " > " + chunkSize);
        }

        long handle = handles.get(currentChunkIndex);
        List<ChunkServer> servers = serversByHandle.get(handle);
        int remaining = chunkSize - currentOffset;

        if (record.length <= remaining) {
            apply(servers, handle, currentOffset, record);
            int[] result = {currentChunkIndex, currentOffset};
            currentOffset += record.length;
            return result;
        }

        int pad = remaining;
        byte[] padding = new byte[pad];
        apply(servers, handle, currentOffset, padding);

        currentChunkIndex++;
        currentOffset = 0;
        handle = handles.get(currentChunkIndex);
        servers = serversByHandle.get(handle);
        apply(servers, handle, 0, record);
        currentOffset = record.length;
        return new int[] {currentChunkIndex, 0};
    }

    private void apply(List<ChunkServer> servers, long handle, int offset, byte[] data) {
        byte[] current = servers.get(0).get(handle);
        int needed = offset + data.length;
        byte[] grown = current;
        if (needed > grown.length) {
            grown = Arrays.copyOf(grown, needed);
        }
        System.arraycopy(data, 0, grown, offset, data.length);
        for (ChunkServer server : servers) {
            server.put(handle, grown);
        }
    }
}
