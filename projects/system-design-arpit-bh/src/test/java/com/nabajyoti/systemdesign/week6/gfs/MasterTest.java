package com.nabajyoti.systemdesign.week6.gfs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class MasterTest {

    @Test
    // the master returns the ordered chunk handles recorded for a file
    void returnsOrderedHandlesForFile() {
        Master master = new Master();
        master.recordFile("a.txt", List.of(100L, 101L, 102L));
        assertEquals(List.of(100L, 101L, 102L), master.chunkHandles("a.txt"));
    }

    @Test
    // the master returns the chunkserver ids recorded for a handle
    void returnsLocationsForHandle() {
        Master master = new Master();
        master.recordLocations(100L, List.of(1, 2));
        assertEquals(List.of(1, 2), master.locations(100L));
    }

    @Test
    // a file with no recorded handles returns an empty list
    void unknownFileReturnsEmptyList() {
        Master master = new Master();
        assertEquals(List.of(), master.chunkHandles("missing.txt"));
    }

    @Test
    // a handle with no recorded locations returns an empty list
    void unknownHandleReturnsEmptyList() {
        Master master = new Master();
        assertEquals(List.of(), master.locations(999L));
    }
}