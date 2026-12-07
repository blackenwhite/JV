package com.nabajyoti.systemdesign.week6.lsm;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Optional;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ManifestTest {

    @TempDir
    Path tmpDir;

    @Test
    void emptyManifestStartsAtRunIdOne() {
        Manifest manifest = Manifest.empty();

        assertEquals(1, manifest.nextRunId());
        assertTrue(manifest.runIdByLevel().isEmpty());
        assertEquals(1, manifest.bottomLevel());
    }

    @Test
    void oneRunPerLevelRoundTripsThroughText() {
        Manifest manifest = Manifest.empty().withRun(1, 2).withRun(2, 3);

        Manifest parsed = Manifest.parse(manifest.format());

        assertEquals(4, parsed.nextRunId());
        assertEquals(Optional.of(2L), parsed.runIdAt(1));
        assertEquals(Optional.of(3L), parsed.runIdAt(2));
        assertEquals(2, parsed.bottomLevel());
    }

    @Test
    void withRunReplacesTheRunOnThatLevel() {
        Manifest manifest = Manifest.empty().withRun(1, 1).withRun(1, 2);

        assertEquals(Optional.of(2L), manifest.runIdAt(1));
        assertEquals(1, manifest.runIdByLevel().size());
        assertEquals(3, manifest.nextRunId());
    }

    @Test
    void parseRejectsTwoRunsOnTheSameLevel() {
        assertThrows(IllegalArgumentException.class, () -> Manifest.parse("nextRunId 4\n1 1\n1 2\n"));
    }

    @Test
    void constructorRejectsTheSameRunOnTwoLevels() {
        TreeMap<Integer, Long> levels = new TreeMap<>();
        levels.put(1, 5L);
        levels.put(2, 5L);

        assertThrows(IllegalArgumentException.class, () -> new Manifest(6, levels));
    }

    @Test
    void manifestWriteReadRoundTrip() throws Exception {
        Manifest original = Manifest.empty().withRun(1, 7).withRun(2, 9);
        Manifest.write(tmpDir, original);

        Optional<Manifest> loaded = Manifest.read(tmpDir);

        assertTrue(loaded.isPresent());
        assertEquals(original.nextRunId(), loaded.get().nextRunId());
        assertEquals(original.runIdByLevel(), loaded.get().runIdByLevel());
        assertEquals(original.bottomLevel(), loaded.get().bottomLevel());
    }

    // Checks the legacy default floor and that manifest updates and serialization preserve it.
    @Test
    void walFloorDefaultsToMinusOneAndSurvivesManifestChanges() {
        Manifest legacy = Manifest.parse("nextRunId 2\n1 1\n");

        assertEquals(-1L, legacy.walFloor());

        Manifest floored = legacy.withWalFloor(0);
        assertEquals(0L, floored.walFloor());
        assertEquals(0L, floored.withRun(2, 2).walFloor());
        assertEquals(0L, floored.withoutLevel(1).walFloor());
        assertEquals(0L, Manifest.parse(floored.format()).walFloor());
    }

    // Checks that the WAL floor cannot move backwards or below the sentinel.
    @Test
    void walFloorCannotMoveBackwardsOrBelowMinusOne() {
        Manifest floorZero = Manifest.empty().withWalFloor(0);

        assertThrows(IllegalArgumentException.class, () -> floorZero.withWalFloor(-1));
        assertThrows(IllegalArgumentException.class, () -> Manifest.empty().withWalFloor(-2));
    }
}
