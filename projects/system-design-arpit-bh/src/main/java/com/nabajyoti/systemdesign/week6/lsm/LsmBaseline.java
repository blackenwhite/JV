package com.nabajyoti.systemdesign.week6.lsm;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.stream.Stream;

public final class LsmBaseline {

    static final int RECORDS = 100_000;
    static final int RUN_SIZE = 1_000;
    static final int RUNS = RECORDS / RUN_SIZE;
    static final int RANGE_WIDTH = 10;
    static final int RANGE_OPS = 200;
    static final int GET_OPS = 200;
    static final long SEED = 42L;
    static final int WARMUP_ITERATIONS = 3;
    static final int RECORDED_ITERATIONS = 5;

    static final long RUN_BYTES =
            (long) RUN_SIZE * RecordFormat.RECORD_BYTES + RecordFormat.FOOTER_BYTES;
    static final long TOTAL_BYTES = (long) RUNS * RUN_BYTES;

    private LsmBaseline() {
    }

    public static void main(String[] args) {
        List<Iteration> recorded = new ArrayList<>();
        for (int i = 1; i <= WARMUP_ITERATIONS + RECORDED_ITERATIONS; i++) {
            boolean warmup = i <= WARMUP_ITERATIONS;
            Iteration result = runIteration(i);
            System.out.println(result);
            if (!warmup) {
                recorded.add(result);
            }
        }
        summarize(recorded);
        writeCsv(Path.of("week6-lsm/data/baseline.csv"), recorded);
    }

    private static Iteration runIteration(int index) {
        Path directory;
        try {
            directory = Files.createTempDirectory("lsm-baseline-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        try (LsmStore store = LsmStore.open(directory)) {
            Random random = new Random(SEED);

            long start = System.nanoTime();
            for (int key = 0; key < RECORDS; key++) {
                store.put(key, valueFor(key));
            }
            double ingestMs = (System.nanoTime() - start) / 1e6;

            check(store.runCount() == RUNS, "runCount " + store.runCount() + " != " + RUNS);
            check(store.memtableSize() == 0, "memtable not empty after ingest");
            long bytesOnDisk = sstBytes(directory);

            long[] range = new long[RANGE_OPS];
            for (int i = 0; i < RANGE_OPS; i++) {
                int lo = random.nextInt(RECORDS - RANGE_WIDTH + 1);
                int hi = lo + RANGE_WIDTH;
                long started = System.nanoTime();
                var result = store.range(lo, hi);
                range[i] = System.nanoTime() - started;
                check(result.size() == RANGE_WIDTH,
                        "range(" + lo + "," + hi + ") returned " + result.size() + " keys");
                check(result.firstKey() == lo && result.lastKey() == hi - 1,
                        "range(" + lo + "," + hi + ") bounds wrong");
                for (var entry : result.entrySet()) {
                    check(entry.getValue() == valueFor(entry.getKey()),
                            "range value mismatch at " + entry.getKey());
                }
            }

            long[] hit = new long[GET_OPS];
            long hitRuns = 0;
            long hitReads = 0;
            for (int i = 0; i < GET_OPS; i++) {
                int key = random.nextInt(RECORDS);
                long started = System.nanoTime();
                var found = store.get(key);
                hit[i] = System.nanoTime() - started;
                check(found.isPresent() && found.get() == valueFor(key),
                        "get hit failed at " + key);
                hitRuns += store.lastGetRunsProbed();
                hitReads += store.lastGetDiskReads();
            }

            long[] miss = new long[GET_OPS];
            long missRuns = 0;
            long missReads = 0;
            for (int i = 0; i < GET_OPS; i++) {
                int key = RECORDS + random.nextInt(RECORDS);
                long started = System.nanoTime();
                var found = store.get(key);
                miss[i] = System.nanoTime() - started;
                check(found.isEmpty(), "get miss returned a value at " + key);
                missRuns += store.lastGetRunsProbed();
                missReads += store.lastGetDiskReads();
            }
            check(missRuns == (long) GET_OPS * RUNS,
                    "miss probed " + missRuns + " runs, expected " + (long) GET_OPS * RUNS);

            return new Iteration(index, ingestMs, new OpStats(range), new OpStats(hit), new OpStats(miss),
                    hitRuns / (double) GET_OPS, hitReads / (double) GET_OPS,
                    missRuns / (double) GET_OPS, missReads / (double) GET_OPS,
                    store.runCount(), bytesOnDisk);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            try {
                deleteRecursively(directory);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    private static int valueFor(int key) {
        return key * 31 + 7;
    }

    private static long sstBytes(Path directory) throws IOException {
        long total = 0;
        int count = 0;
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                check(!name.endsWith(".tmp"), "stray temp file " + name);
                if (!name.startsWith("run-") || !name.endsWith(".sst")) {
                    continue;
                }
                long size = Files.size(file);
                check(size == RUN_BYTES,
                        name + " is " + size + " bytes, expected " + RUN_BYTES);
                total += size;
                count++;
            }
        }
        check(count == RUNS, "found " + count + " run files, expected " + RUNS);
        check(total == TOTAL_BYTES,
                "runs total " + total + " bytes, expected " + TOTAL_BYTES);
        return total;
    }

    private static void deleteRecursively(Path directory) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    private static void summarize(List<Iteration> recorded) {
        System.out.println();
        System.out.printf(Locale.US, "recorded medians (n=%d)%n", recorded.size());
        System.out.printf(Locale.US, "%-12s %12s %12s %12s %10s%n",
                "workload", "median", "min", "max", "unit");
        summaryRow("ingest100k", recorded, i -> i.ingestMs, "ms");
        summaryRow("range10", recorded, i -> i.range.medianMs(), "ms/op");
        summaryRow("get_hit", recorded, i -> i.hit.medianMs(), "ms/op");
        summaryRow("get_miss", recorded, i -> i.miss.medianMs(), "ms/op");
        System.out.printf(Locale.US, "get_hit  runs_probed_mean=%.1f disk_reads_mean=%.1f%n",
                mean(recorded, i -> i.hitRunsProbed), mean(recorded, i -> i.hitDiskReads));
        System.out.printf(Locale.US, "get_miss runs_probed_mean=%.1f disk_reads_mean=%.1f%n",
                mean(recorded, i -> i.missRunsProbed), mean(recorded, i -> i.missDiskReads));
        System.out.printf(Locale.US, "anchors  runs=%d bytes=%d seed=%d%n",
                recorded.getLast().runCount, recorded.getLast().bytesOnDisk, SEED);
    }

    private static void summaryRow(String name, List<Iteration> recorded,
                                   java.util.function.ToDoubleFunction<Iteration> metric,
                                   String unit) {
        double[] values = new double[recorded.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = metric.applyAsDouble(recorded.get(i));
        }
        Arrays.sort(values);
        System.out.printf(Locale.US, "%-12s %12.3f %12.3f %12.3f %10s%n",
                name, median(values), values[0], values[values.length - 1], unit);
    }

    private static double mean(List<Iteration> recorded,
                               java.util.function.ToDoubleFunction<Iteration> metric) {
        double sum = 0;
        for (Iteration iteration : recorded) {
            sum += metric.applyAsDouble(iteration);
        }
        return sum / recorded.size();
    }

    private static double median(double[] sorted) {
        int n = sorted.length;
        if (n % 2 == 1) {
            return sorted[n / 2];
        }
        return (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0;
    }

    private static void writeCsv(Path csv, List<Iteration> recorded) {
        StringBuilder out = new StringBuilder();
        out.append("workload,iteration,ops,total_ms,us_per_op,median_op_ms,p95_op_ms,")
                .append("runs_probed_mean,disk_reads_mean,bytes_on_disk\n");
        int iteration = 1;
        for (Iteration i : recorded) {
            row(out, "ingest100k", iteration, RECORDS, i.ingestMs, i.ingestMs * 1000.0 / RECORDS,
                    Double.NaN, Double.NaN, Double.NaN, Double.NaN, i.bytesOnDisk);
            row(out, "range10", iteration, RANGE_OPS, i.range.totalMs(), i.range.usPerOp(),
                    i.range.medianMs(), i.range.p95Ms(), Double.NaN, Double.NaN, i.bytesOnDisk);
            row(out, "get_hit", iteration, GET_OPS, i.hit.totalMs(), i.hit.usPerOp(),
                    i.hit.medianMs(), i.hit.p95Ms(), i.hitRunsProbed, i.hitDiskReads, i.bytesOnDisk);
            row(out, "get_miss", iteration, GET_OPS, i.miss.totalMs(), i.miss.usPerOp(),
                    i.miss.medianMs(), i.miss.p95Ms(), i.missRunsProbed, i.missDiskReads, i.bytesOnDisk);
            iteration++;
        }
        try {
            Path parent = csv.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(csv, out.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void row(StringBuilder out, String workload, int iteration, int ops,
                            double totalMs, double usPerOp, double medianOpMs, double p95OpMs,
                            double runsProbedMean, double diskReadsMean, long bytesOnDisk) {
        out.append(workload).append(',')
                .append(iteration).append(',')
                .append(ops).append(',')
                .append(format(totalMs)).append(',')
                .append(format(usPerOp)).append(',')
                .append(format(medianOpMs)).append(',')
                .append(format(p95OpMs)).append(',')
                .append(format(runsProbedMean)).append(',')
                .append(format(diskReadsMean)).append(',')
                .append(bytesOnDisk).append('\n');
    }

    private static String format(double value) {
        return Double.isNaN(value) ? "" : String.format(Locale.US, "%.3f", value);
    }

    private record Iteration(int index, double ingestMs, OpStats range, OpStats hit, OpStats miss,
                             double hitRunsProbed, double hitDiskReads,
                             double missRunsProbed, double missDiskReads,
                             int runCount, long bytesOnDisk) {
        @Override
        public String toString() {
            return String.format(Locale.US,
                    "run %d%s: ingest %.3f ms | range10 median %.3f ms | get_hit median %.3f ms | "
                            + "get_miss median %.3f ms | runs %d bytes %d",
                    index, index <= WARMUP_ITERATIONS ? " (warmup)" : "", ingestMs,
                    range.medianMs(), hit.medianMs(), miss.medianMs(), runCount, bytesOnDisk);
        }
    }

    private static final class OpStats {
        private final long[] nanos;

        OpStats(long[] nanos) {
            this.nanos = nanos;
        }

        double totalMs() {
            long sum = 0;
            for (long value : nanos) {
                sum += value;
            }
            return sum / 1e6;
        }

        double usPerOp() {
            return totalMs() * 1000.0 / nanos.length;
        }

        double medianMs() {
            return percentileMs(0.50);
        }

        double p95Ms() {
            return percentileMs(0.95);
        }

        private double percentileMs(double percentile) {
            long[] sorted = nanos.clone();
            Arrays.sort(sorted);
            int index = (int) Math.ceil(percentile * sorted.length) - 1;
            index = Math.max(0, Math.min(index, sorted.length - 1));
            return sorted[index] / 1e6;
        }
    }
}
