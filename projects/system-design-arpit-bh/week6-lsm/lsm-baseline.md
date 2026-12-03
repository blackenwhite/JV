# LSM Week 2 baseline

The Week 2 LSM is correct but intentionally slow. This file records how slow, so Week 3 has a "before" number to beat. Nothing here changes production code.

The raw per-iteration data is `week6-lsm/data/baseline.csv`.

## Environment

- Apple M1, 8 GB RAM, macOS 27.2.1, 8 cores.
- OpenJDK 23.0.2+7-58, default flags. No JMH.
- Load average was 1.2 to 1.9 during the runs. The harness runs as one process with no concurrent builds.
- Page cache was warm: each iteration writes its own data and then reads it back in the same process.

## Command

```bash
bash week6-lsm/regenerate.sh
```

The script compiles `:system-design-arpit-bh` and then runs:

```bash
java -cp build/classes/java/main com.nabajyoti.systemdesign.week6.lsm.LsmBaseline
```

from the project directory, which writes `week6-lsm/data/baseline.csv`.

## Dataset and anchors

Each iteration creates a fresh temporary directory and performs 100,000 sequential `put`s of keys `0..99_999` with `value = key * 31 + 7`.

That produces exactly:

- `runCount() == 100` and an empty memtable, because `MEMTABLE_RECORD_LIMIT` is 1000 and the last `put` triggers the 100th flush.
- 100 `run-*.sst` files of 9008 bytes each. 9008 = 1000 records × 9 bytes + 8-byte footer.
- 900,800 bytes of runs in total, with no leftover `.tmp` files.

The harness checks all of these every iteration and throws if they fail. It also checks that:

- every `range(lo, lo+10)` returns exactly 10 keys with the right values and bounds;
- every `get` hit returns the stored value;
- every `get` miss returns empty and probes all 100 runs.

Protocol: 3 warmup iterations, then 5 recorded iterations, fixed seed 42. Reported numbers are the median of the 5 recorded iterations.

## Results

| Workload | Measures | Median | Min | Max | Unit |
|---|---|---|---|---|---|
| `ingest100k` | 100,000 `put`s including 100 flushes | 893.167 | 822.641 | 907.773 | ms total |
| `range10` | 200 random 10-key windows over 100 runs | 45.140 | 45.061 | 45.292 | ms/op |
| `get` hit | 200 random present keys | 0.197 | 0.196 | 0.248 | ms/op |
| `get` miss | 200 random absent keys | 0.450 | 0.450 | 0.472 | ms/op |

Derived details from the same run:

- `ingest100k` costs 8.93 µs per record end to end.
- `get` hit probes 49.4 runs and 444.2 positional reads on average. A present key is equally likely to sit in any of the 100 runs, so about half the runs are searched.
- `get` miss probes 100.0 runs and 1000.0 positional reads on average, about 10 binary-search reads per run.
- `range10` p95 is 45.7 to 48.0 ms per call. `get` hit p95 is about 0.40 ms in four of the five recorded iterations and 0.93 ms in one. `get` miss p95 is 0.45 to 0.51 ms.

Three full runs were executed. Their medians were:

| Run | `ingest100k` | `range10` | `get` hit | `get` miss |
|---|---|---|---|---|
| 1 | 846.741 ms | 45.134 ms | 0.198 ms | 0.452 ms |
| 2 | 846.900 ms | 45.071 ms | 0.197 ms | 0.452 ms |
| 3 (committed CSV) | 893.167 ms | 45.140 ms | 0.197 ms | 0.450 ms |

`range10` and `get` agree within about 1% across runs. The `ingest100k` median moved by up to 5%, which is the noisiest number here and the one most exposed to machine load.

## What this does and does not show

- **`ingest100k` is not flush-only.** It includes 100,000 `TreeMap` inserts, 100,000 record writes, 100 fsyncs, and 100 atomic renames. It is an upper bound on the earlier ~120 ms flush-only anecdote, not a reproduction of it.
- **`range10` is a worst case.** `SsTable.entriesInRange` scans all 1000 records in every run, so each 10-key call reads about 100,000 records regardless of the window. The measured 45 ms supersedes the earlier ~54 ms range anecdote; this harness does not reproduce that anecdote's original setup.
- **The cause is not identified.** The harness times the existing paths and changes nothing. The investigation into how much of the write cost is record writes versus per-run fsync/rename is parked, so this file makes no cause claim.
- **Small gaps are noise.** One machine, warm page cache, no CPU pinning, no JMH. Across the three runs, `range10` and `get` moved by about 1% and `ingest100k` by about 5%. Treat differences of that size as run-to-run variation.
- **Manual only.** Nothing in `gradle test` is timing-based.

## Week 3 target

Beat these medians without breaking the correctness tests. The largest headroom is in `range10` (full scan of every run) and `ingest100k` (one write syscall per record plus 100 fsyncs).

## Week 3 result (Step A)

`bash projects/system-design-arpit-bh/week6-lsm/regenerate.sh` from the repo root: `BUILD SUCCESSFUL`; no correctness assertion failed; `runs=2`; `memtableSize==0`; `missRuns < GET_OPS * runCount`. Median of `n=5` recorded iterations after 3 warmups; `seed=42`. `get_miss` prints `0.000` at 3 decimals, not proof of exactly zero.

| workload | Week 2 before | Week 3 after | meaning |
|---|---:|---:|---|
| `ingest100k` | 893.167 ms | 1705.786 ms | **worse**; range 1690.625-1721.606 ms |
| `range10` | 45.140 ms/op | 0.110 ms/op | **much better**; range 0.109-0.115 ms/op |
| `get` hit | 0.197 ms/op | 0.115 ms/op | **better**; range 0.114-0.128 ms/op |
| `get` miss | 0.450 ms/op | prints `0.000` ms/op | **better**; rounded output, not exact zero |
| run count | `runCount=100` | `runs=2` | **fewer runs**; one L1 + one L2; bottom level 2 |

Derived details: `get_hit runs_probed_mean=1.0 disk_reads_mean=233.7`; `get_miss runs_probed_mean=0.0 disk_reads_mean=0.9`. `bytes_written=9810872`; `write_amp=10.901`. Read-path wins + fewer runs; ingest regression. Directional, not a controlled same-machine A/B proof without profiling.

WA = bytesWrittenToRunFiles / (100_000 * 9). Run-file bytes only (records + footer). Exclude MANIFEST. Do not compute WA from live file size after compaction.
