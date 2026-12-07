package com.nabajyoti.systemdesign.week6.lsm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

public final class LsmWriteLoad {

    private static final int N = 50001;
    private static final int THREADS = 100;

    private LsmWriteLoad() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        Path directory = Files.createTempDirectory("lsm-write-load-");
        boolean checkPrinted = false;
        try {
            int[] keys = new int[N];
            int[] values = new int[N];
            boolean[] succeeded = new boolean[N];
            AtomicInteger putErrors = new AtomicInteger();
            long elapsedNanos;

            try (LsmStore store = LsmStore.open(directory)) {
                elapsedNanos = writeConcurrently(store, keys, values, succeeded, putErrors);
                double writesPerSecond = N * 1_000_000_000.0 / elapsedNanos;
                System.out.printf("N=%d threads=%d elapsed_ms=%.3f writes_per_second=%.2f "
                                + "puts_threw=%d result_valid=%s%n",
                        N, THREADS, elapsedNanos / 1_000_000.0, writesPerSecond,
                        putErrors.get(), putErrors.get() == 0);
            }

            try (LsmStore reopened = LsmStore.open(directory)) {
                CheckResult result = checkSavedKeys(reopened, keys, values, succeeded);
                System.out.printf("check=%s successful_puts=%d unique_keys=%d mismatches=%d%n",
                        result.mismatches() == 0 ? "PASS" : "FAIL",
                        result.successfulPuts(), result.uniqueKeys(), result.mismatches());
                checkPrinted = true;
            }
        } catch (IOException | InterruptedException | RuntimeException failure) {
            if (!checkPrinted) {
                System.out.printf("check=NOT_COMPLETED reason=%s%n", failure.getMessage());
            }
            throw failure;
        } finally {
            deleteRecursively(directory);
        }
    }

    private static long writeConcurrently(
            LsmStore store, int[] keys, int[] values, boolean[] succeeded, AtomicInteger putErrors)
            throws InterruptedException {
        AtomicInteger nextIndex = new AtomicInteger();
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch putsReturned = new CountDownLatch(N);
        CountDownLatch workersFinished = new CountDownLatch(THREADS);

        for (int i = 0; i < THREADS; i++) {
            Thread worker = new Thread(() -> {
                ready.countDown();
                awaitUninterruptibly(start);
                try {
                    while (true) {
                        int index = nextIndex.getAndIncrement();
                        if (index >= N) {
                            return;
                        }
                        int key = ThreadLocalRandom.current().nextInt(1_000_000_000);
                        int value = index;
                        keys[index] = key;
                        values[index] = value;
                        try {
                            store.put(key, value);
                            succeeded[index] = true;
                        } catch (IOException | RuntimeException failure) {
                            putErrors.incrementAndGet();
                        } finally {
                            putsReturned.countDown();
                        }
                    }
                } finally {
                    workersFinished.countDown();
                }
            }, "lsm-write-load-" + i);
            worker.start();
        }

        awaitUninterruptibly(ready);
        long startedAt = System.nanoTime();
        start.countDown();
        awaitUninterruptibly(putsReturned);
        long elapsedNanos = System.nanoTime() - startedAt;
        awaitUninterruptibly(workersFinished);
        return elapsedNanos;
    }

    private static CheckResult checkSavedKeys(
            LsmStore store, int[] keys, int[] values, boolean[] succeeded) throws IOException {
        Map<Integer, Set<Integer>> expectedValues = new HashMap<>();
        int successfulPuts = 0;
        for (int i = 0; i < N; i++) {
            if (succeeded[i]) {
                expectedValues.computeIfAbsent(keys[i], ignored -> new HashSet<>()).add(values[i]);
                successfulPuts++;
            }
        }

        int mismatches = 0;
        for (var entry : expectedValues.entrySet()) {
            var actual = store.get(entry.getKey());
            if (actual.isEmpty() || !entry.getValue().contains(actual.get())) {
                mismatches++;
            }
        }
        return new CheckResult(successfulPuts, expectedValues.size(), mismatches);
    }

    private static void awaitUninterruptibly(CountDownLatch latch) {
        boolean interrupted = false;
        while (true) {
            try {
                latch.await();
                break;
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void deleteRecursively(Path directory) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private record CheckResult(int successfulPuts, int uniqueKeys, int mismatches) {
    }
}
