package com.nabajyoti.systemdesign.week6.gfs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class Master {
    private final Map<String, List<Long>> fileHandles = new HashMap<>();
    private final Map<Long, List<Integer>> handleServers = new HashMap<>();

    public void recordFile(String fileName, List<Long> handles) {
        fileHandles.put(fileName, new ArrayList<>(handles));
    }

    public void recordLocations(long handle, List<Integer> serverIds) {
        handleServers.put(handle, new ArrayList<>(serverIds));
    }

    public List<Long> chunkHandles(String fileName) {
        List<Long> handles = fileHandles.get(fileName);
        if (handles == null) {
            return List.of();
        }
        return new ArrayList<>(handles);
    }

    public List<Integer> locations(long handle) {
        List<Integer> servers = handleServers.get(handle);
        if (servers == null) {
            return List.of();
        }
        return new ArrayList<>(servers);
    }
}