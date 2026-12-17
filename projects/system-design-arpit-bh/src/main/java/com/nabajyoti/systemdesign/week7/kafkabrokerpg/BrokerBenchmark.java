package com.nabajyoti.systemdesign.week7.kafkabrokerpg;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class BrokerBenchmark {
    private static final String URL = "jdbc:postgresql://localhost:5436/kafkabrokerpg";
    private static final String USER = "postgres";
    private static final String PASSWORD = "postgres";
    private static final int PARTITIONS = 3;
    private static final int RECORDS = 100;
    private static final int WARMUPS = 3;
    private static final int MEASURED_RUNS = 5;

    private BrokerBenchmark() {
    }

    public static void main(String[] args) {
        run("append", BrokerBenchmark::appendRun);
        run("read", BrokerBenchmark::readRun);
        run("end-to-end", BrokerBenchmark::endToEndRun);
    }

    private static void run(String name, RunFunction function) {
        System.out.printf("%n[%s] warm-up runs=%d measured runs=%d records=%d partitions=%d%n",
                name, WARMUPS, MEASURED_RUNS, RECORDS, PARTITIONS);

        for (int i = 0; i < WARMUPS; i++) {
            function.run(name + "-warmup-" + i, false);
        }

        List<RunResult> results = new ArrayList<>();
        for (int i = 0; i < MEASURED_RUNS; i++) {
            RunResult result = function.run(name + "-measured-" + i, true);
            results.add(result);
            System.out.printf(
                    "run=%d throughput_records_per_second=%.2f elapsed_ms=%.3f errors=%d verified_records=%d p95_latency_ms=%.3f%n",
                    i + 1,
                    result.throughputRecordsPerSecond(),
                    result.elapsedNanos() / 1_000_000.0,
                    result.errors(),
                    result.verifiedRecords(),
                    percentileMs(result.latenciesNanos(), 95));
        }

        List<Double> throughputs = results.stream()
                .map(RunResult::throughputRecordsPerSecond)
                .sorted()
                .toList();
        double median = throughputs.get(throughputs.size() / 2);
        double min = throughputs.getFirst();
        double max = throughputs.getLast();
        long errors = results.stream().mapToLong(RunResult::errors).sum();
        long verified = results.stream().mapToLong(RunResult::verifiedRecords).sum();
        List<Long> allLatencies = results.stream()
                .flatMap(result -> result.latenciesNanos().stream())
                .toList();

        System.out.printf(
                "summary median_records_per_second=%.2f range_records_per_second=%.2f..%.2f total_errors=%d verified_records=%d aggregate_p95_latency_ms=%.3f%n",
                median, min, max, errors, verified, percentileMs(allLatencies, 95));
    }

    private static RunResult appendRun(String topic, boolean measured) {
        Broker broker = new Broker(URL, USER, PASSWORD);
        broker.create(topic, PARTITIONS);
        List<Long> latencies = new ArrayList<>();
        int errors = 0;
        int successful = 0;

        for (int i = 0; i < RECORDS; i++) {
            byte[] key = key(i);
            byte[] value = value(i);
            long start = System.nanoTime();
            try {
                broker.append(topic, key, value);
                successful++;
            } catch (RuntimeException exception) {
                errors++;
            } finally {
                latencies.add(System.nanoTime() - start);
            }
        }

        long elapsed = latencies.stream().mapToLong(Long::longValue).sum();
        int verified = verifyAllRecords(topic);
        errors += RECORDS - verified;
        new Broker(URL, USER, PASSWORD).delete(topic);
        return new RunResult(successful, elapsed, errors, verified, latencies);
    }

    private static RunResult readRun(String topic, boolean measured) {
        populate(topic);
        Broker broker = new Broker(URL, USER, PASSWORD);
        List<Long> latencies = new ArrayList<>();
        int errors = 0;
        int verified = 0;
        long startAll = System.nanoTime();

        for (int partition = 0; partition < PARTITIONS; partition++) {
            long start = System.nanoTime();
            try {
                List<Broker.BrokerRecord> records = broker.read(topic, partition, 0L);
                List<Integer> expected = expectedIndices(partition);
                for (Broker.BrokerRecord record : records) {
                    int offset = (int) record.offset();
                    if (offset >= 0
                            && offset < expected.size()
                            && Arrays.equals(record.key(), key(expected.get(offset)))
                            && Arrays.equals(record.value(), value(expected.get(offset)))) {
                        verified++;
                    } else {
                        errors++;
                    }
                }
                errors += expected.size() - records.size();
            } catch (RuntimeException exception) {
                errors++;
            } finally {
                latencies.add(System.nanoTime() - start);
            }
        }

        long elapsed = System.nanoTime() - startAll;
        new Broker(URL, USER, PASSWORD).delete(topic);
        return new RunResult(verified, elapsed, errors, verified, latencies);
    }

    private static RunResult endToEndRun(String topic, boolean measured) {
        Broker broker = new Broker(URL, USER, PASSWORD);
        broker.create(topic, PARTITIONS);
        List<Long> latencies = new ArrayList<>();
        int errors = 0;
        int appended = 0;
        long startAll = System.nanoTime();

        for (int i = 0; i < RECORDS; i++) {
            long start = System.nanoTime();
            try {
                broker.append(topic, key(i), value(i));
                appended++;
            } catch (RuntimeException exception) {
                errors++;
            } finally {
                latencies.add(System.nanoTime() - start);
            }
        }

        int verified = verifyAllRecords(topic);
        errors += RECORDS - verified;
        for (int partition = 0; partition < PARTITIONS; partition++) {
            long start = System.nanoTime();
            try {
                List<Broker.BrokerRecord> records = broker.read(topic, partition, 0L);
                List<Integer> expected = expectedIndices(partition);
                for (Broker.BrokerRecord record : records) {
                    int offset = (int) record.offset();
                    if (offset < 0
                            || offset >= expected.size()
                            || !Arrays.equals(record.key(), key(expected.get(offset)))
                            || !Arrays.equals(record.value(), value(expected.get(offset)))) {
                        errors++;
                    }
                }
                errors += expected.size() - records.size();
            } catch (RuntimeException exception) {
                errors++;
            } finally {
                latencies.add(System.nanoTime() - start);
            }
        }

        long elapsed = System.nanoTime() - startAll;
        new Broker(URL, USER, PASSWORD).delete(topic);
        return new RunResult(appended, elapsed, errors, verified, latencies);
    }

    private static void populate(String topic) {
        Broker broker = new Broker(URL, USER, PASSWORD);
        broker.create(topic, PARTITIONS);
        for (int i = 0; i < RECORDS; i++) {
            broker.append(topic, key(i), value(i));
        }
    }

    private static int verifyAllRecords(String topic) {
        Broker broker = new Broker(URL, USER, PASSWORD);
        int verified = 0;
        for (int partition = 0; partition < PARTITIONS; partition++) {
            List<Broker.BrokerRecord> records = broker.read(topic, partition, 0L);
            List<Integer> expected = expectedIndices(partition);
            for (Broker.BrokerRecord record : records) {
                int offset = (int) record.offset();
                if (offset >= 0
                        && offset < expected.size()
                        && Arrays.equals(record.key(), key(expected.get(offset)))
                        && Arrays.equals(record.value(), value(expected.get(offset)))) {
                    verified++;
                }
            }
        }
        return verified;
    }

    private static byte[] key(int index) {
        return String.format("key-%05d", index).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] value(long index) {
        return String.format("value-%05d", index).getBytes(StandardCharsets.UTF_8);
    }

    private static List<Integer> expectedIndices(int partition) {
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < RECORDS; i++) {
            if (partitionForKey(key(i)) == partition) {
                indices.add(i);
            }
        }
        return indices;
    }

    private static int partitionForKey(byte[] key) {
        return Math.floorMod(Arrays.hashCode(key), PARTITIONS);
    }

    private static double percentileMs(List<Long> values, int percentile) {
        if (values.isEmpty()) {
            return 0.0;
        }
        List<Long> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int index = (int) Math.ceil(percentile / 100.0 * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(index, sorted.size() - 1))) / 1_000_000.0;
    }

    @FunctionalInterface
    private interface RunFunction {
        RunResult run(String topic, boolean measured);
    }

    private record RunResult(
            int records,
            long elapsedNanos,
            int errors,
            int verifiedRecords,
            List<Long> latenciesNanos) {
        private double throughputRecordsPerSecond() {
            return records / (elapsedNanos / 1_000_000_000.0);
        }
    }
}
