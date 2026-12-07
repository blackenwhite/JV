package com.nabajyoti.systemdesign.week6.lsm;

import java.io.IOException;
import java.util.Collections;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

public final class Manifest {

    public static final String FILE_NAME = "MANIFEST";

    private static final Pattern NEXT_RUN_ID = Pattern.compile("nextRunId (\\d+)");
    private static final Pattern LEVEL_RUN = Pattern.compile("(\\d+) (\\d+)");

    private final long nextRunId;
    private final NavigableMap<Integer, Long> runIdByLevel;

    private static final Pattern WAL_FLOOR = Pattern.compile("walFloor (-?\\d+)");

    private final long walFloor;

    public Manifest(long nextRunId, NavigableMap<Integer, Long> runIdByLevel) {
        this(nextRunId, runIdByLevel, -1);
    }

    private Manifest(long nextRunId, NavigableMap<Integer, Long> runIdByLevel, long walFloor) {
        if (nextRunId < 1) {
            throw new IllegalArgumentException("nextRunId must be at least 1");
        }
        if (walFloor < -1) {
            throw new IllegalArgumentException("walFloor must be at least -1");
        }
        TreeMap<Integer, Long> copy = new TreeMap<>(runIdByLevel);
        long highestRunId = 0;
        for (var assignment : copy.entrySet()) {
            int level = assignment.getKey();
            long runId = assignment.getValue();
            if (level < 1) {
                throw new IllegalArgumentException("level must be at least 1");
            }
            if (runId < 1) {
                throw new IllegalArgumentException("run id must be at least 1");
            }
            highestRunId = Math.max(highestRunId, runId);
        }
        if (copy.values().stream().distinct().count() != copy.size()) {
            throw new IllegalArgumentException("each run id can appear on at most one level");
        }
        if (nextRunId <= highestRunId) {
            throw new IllegalArgumentException("nextRunId must be greater than every listed run id");
        }
        this.nextRunId = nextRunId;
        this.runIdByLevel = Collections.unmodifiableNavigableMap(copy);
        this.walFloor = walFloor;
    }

    public static Manifest empty() {
        return new Manifest(1, new TreeMap<>());
    }

    public long nextRunId() {
        return nextRunId;
    }

    public NavigableMap<Integer, Long> runIdByLevel() {
        return runIdByLevel;
    }

    public Optional<Long> runIdAt(int level) {
        return Optional.ofNullable(runIdByLevel.get(level));
    }

    public int bottomLevel() {
        if (runIdByLevel.isEmpty()) {
            return 1;
        }
        return runIdByLevel.lastKey();
    }


    public Manifest withRun(int level, long runId) {
        TreeMap<Integer, Long> next = new TreeMap<>(runIdByLevel);
        next.put(level, runId);
        return new Manifest(Math.max(nextRunId, runId + 1), next, walFloor);
    }

    public Manifest withoutLevel(int level) {
        TreeMap<Integer, Long> next = new TreeMap<>(runIdByLevel);
        next.remove(level);
        return new Manifest(nextRunId, next, walFloor);
    }

    public String format() {
        StringBuilder text = new StringBuilder();
        text.append("nextRunId ").append(nextRunId).append('\n');
        text.append("walFloor ").append(walFloor).append('\n');
        for (var assignment : runIdByLevel.entrySet()) {
            text.append(assignment.getKey()).append(' ').append(assignment.getValue()).append('\n');
        }
        return text.toString();
    }

    public static Manifest parse(String text) {
        String[] lines = text.split("\n", -1);
        if (lines.length == 0 || lines[0].isEmpty()) {
            throw new IllegalArgumentException("missing nextRunId");
        }
        Matcher header = NEXT_RUN_ID.matcher(lines[0]);
        if (!header.matches()) {
            throw new IllegalArgumentException("missing nextRunId");
        }
        long nextRunId = Long.parseLong(header.group(1));
        long walFloor = -1;
        boolean foundWalFloor = false;
        TreeMap<Integer, Long> runIdByLevel = new TreeMap<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isEmpty()) {
                continue;
            }
            Matcher floor = WAL_FLOOR.matcher(line);
            if (floor.matches()) {
                if (foundWalFloor) {
                    throw new IllegalArgumentException("duplicate walFloor");
                }
                walFloor = Long.parseLong(floor.group(1));
                foundWalFloor = true;
                continue;
            }
            Matcher row = LEVEL_RUN.matcher(line);
            if (!row.matches()) {
                throw new IllegalArgumentException("bad level line");
            }
            int level = Integer.parseInt(row.group(1));
            long runId = Long.parseLong(row.group(2));
            if (runIdByLevel.containsKey(level)) {
                throw new IllegalArgumentException("two runs at the same level");
            }
            runIdByLevel.put(level, runId);
        }
        return new Manifest(nextRunId, runIdByLevel, walFloor);
    }

    public static void write(Path directory, Manifest manifest) throws IOException {
        writeTmp(directory, manifest);
        fsyncTmp(directory);
        renameTmp(directory);
    }

    public static void fsyncTmp(Path directory) throws IOException {
        try (FileChannel channel = FileChannel.open(
                directory.resolve(FILE_NAME + ".tmp"),
                StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }

    public static void renameTmp(Path directory) throws IOException {
        Files.move(
                directory.resolve(FILE_NAME + ".tmp"),
                directory.resolve(FILE_NAME),
                StandardCopyOption.ATOMIC_MOVE);
    }

    public static void writeTmp(Path directory, Manifest manifest) throws IOException {
        byte[] bytes = manifest.format().getBytes(StandardCharsets.UTF_8);
        try (FileChannel channel = FileChannel.open(
                directory.resolve(FILE_NAME + ".tmp"),
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE)) {
            channel.write(ByteBuffer.wrap(bytes));
        }
    }

    public static Optional<Manifest> read(Path directory) throws IOException {
        Path file = directory.resolve(FILE_NAME);
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        return Optional.of(Manifest.parse(Files.readString(file)));
    }

    public long walFloor() {
        return walFloor;
    }

    public Manifest withWalFloor(long floor) {
        if (floor < walFloor) {
            throw new IllegalArgumentException("walFloor must not decrease");
        }
        return new Manifest(nextRunId, runIdByLevel, floor);
    }

}
