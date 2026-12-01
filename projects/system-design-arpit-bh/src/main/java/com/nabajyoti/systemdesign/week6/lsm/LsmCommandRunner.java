package com.nabajyoti.systemdesign.week6.lsm;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.NavigableMap;
import java.util.Optional;

public final class LsmCommandRunner {

    private LsmCommandRunner() {
    }

    public static void run(LsmStore store, Reader input, Appendable output) throws IOException {
        BufferedReader reader = input instanceof BufferedReader buffered
                ? buffered
                : new BufferedReader(input);
        String line;
        while ((line = reader.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\\s+");
            switch (parts[0]) {
                case "p" -> store.put(parseInt(parts, 1), parseInt(parts, 2));
                case "d" -> store.delete(parseInt(parts, 1));
                case "s" -> output
                        .append(String.valueOf(store.memtableSize()))
                        .append(' ')
                        .append(String.valueOf(store.runCount()))
                        .append('\n');
                case "g" -> {
                    Optional<Integer> value = store.get(parseInt(parts, 1));
                    output.append(value.map(String::valueOf).orElse(""));
                    output.append('\n');
                }
                case "r" -> {
                    NavigableMap<Integer, Integer> range =
                            store.range(parseInt(parts, 1), parseInt(parts, 2));
                    boolean first = true;
                    for (var entry : range.entrySet()) {
                        if (!first) {
                            output.append(' ');
                        }
                        output.append(String.valueOf(entry.getKey())).append(':').append(String.valueOf(entry.getValue()));
                        first = false;
                    }
                    output.append('\n');
                }
                default -> throw new IllegalArgumentException("unknown command " + parts[0]);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        Path dir = args.length > 1 ? Path.of(args[1]) : Files.createTempDirectory("lsm");
        Reader input = args.length > 0
                ? Files.newBufferedReader(Path.of(args[0]))
                : new InputStreamReader(System.in, StandardCharsets.UTF_8);
        try (LsmStore store = LsmStore.open(dir);
             Reader reader = input) {
            run(store, reader, System.out);
        }
    }

    private static int parseInt(String[] parts, int index) {
        if (index >= parts.length) {
            throw new IllegalArgumentException("missing argument");
        }
        return Integer.parseInt(parts[index]);
    }
}
