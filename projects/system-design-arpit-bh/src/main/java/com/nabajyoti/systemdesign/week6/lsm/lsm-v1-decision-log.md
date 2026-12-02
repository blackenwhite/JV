## Invariants

**I1 (priority 1): Model equivalence.** For any sequence of put, delete, get, range, flush, and close + reopen, every `get` and `range` returns exactly what a `TreeMap<Integer, Integer>` returns. Proved by a seeded property test (Checkpoint 2.3).

I1 is only as strong as its op generator. The generator must produce all of these:

- Overwrites of the same key, before and after a flush
- Deletes of present keys and of absent keys, followed by a flush
- `close()` + reopen mid-sequence (covers "close flushes" and run ordering by id)
- Negative keys, and `Integer.MIN_VALUE`, −1, 0, `MAX_VALUE` as both keys and values
- Ranges with lo ≥ hi and with edge-value bounds, compared against `model.subMap(lo, hi)`

**I2 (priority 2): Crash-safe flush.** If the process dies at any step of a flush, reopen shows either the old runs, or the old runs plus the complete new run. Never a partial run, and no existing run is changed. I1 can't catch this because it never crashes. Proved by failure injection (Checkpoint 1.4).

**I3. Crash-safe compaction.** If the process dies at any point during a compaction, reopen shows the same data as before or after it. Never a mix, never lost keys. Old run files are deleted only after the new manifest is in place.

**I4. A Bloom filter never says "no" to a key that's in its run.** That includes tombstones. If a tombstone's key is missing from the filter, `get` skips that run and returns an older, deleted value.

**I5. Tombstones disappear only at the bottom level.** Merging into any higher level keeps them. Drop one too early and a deleted key comes back.

I1 and I2 are unchanged in Week 3. Speed-ups must never change what `get` or `range` returns.

**Design rules that make these true** (implement these; the invariants test them)

1. **R1, newest wins:** `get` checks the memtable, then runs from newer levels to older, and stops at the first value or tombstone. `range` merges all sources first, keeps the newest version per key, then drops tombstones.
2. **R2, tombstones are a flag:** a tombstone is marked with a flag byte, never a reserved value, so every int stays storable.
3. **R3, flush order:** write `.tmp` → fsync → rename → add to run list → clear memtable. `open()` deletes stray `.tmp` files. Week 2 also ordered runs by the id in the file name. Week 3 replaces that recover rule with R4.
4. **R4, manifest is the truth:** a `MANIFEST` file lists which run ids live at which level. It's written like a run: `.tmp` → fsync → rename. On open, runs come from the manifest; run files it doesn't list are deleted.
5. **R5, newer wins in a merge:** level 1 is newer than level 2, and so on. When two runs hold the same key, the merge keeps the version from the newer run.
6. **R6, filters and fences are built from the run's own keys:** at flush/merge time and again on open. No separate file format this week. Week 3 `get`: fence → scan that page. Inner binary search on the page is parked; it must not change get/range answers.

**Mutation check: each planted bug must turn a test red**

Week 2:

| Planted bug | Breaks | Caught by |
| --- | --- | --- |
| Search runs oldest-first | R1 | I1 |
| Filter tombstones per source before the range merge | R1 | I1 |
| Drop tombstones during flush | R1 | I1 |
| Use `MIN_VALUE` as the tombstone marker | R2 | I1 |
| Order runs by `listFiles()` or mtime on open | R3 | I1 |
| Clear the memtable before the rename | R3 | I2 |

Week 3:

| Planted bug | Breaks | Caught by |
| --- | --- | --- |
| Merge keeps the older value for a duplicate key | R5 | I1 (compaction model test) |
| Drop tombstones when merging into a non-bottom level | I5 | I1 (compaction model test) |
| Leave tombstone keys out of the Bloom filter | I4 | I1 (get after delete + flush) |
| Delete old run files before the manifest rename | R4 | I3 (crash test) |
| Write the manifest directly instead of `.tmp` → rename | R4 | I3 (crash test) |
| Fence lookup picks the page after the right one | R6 | I1 (get and range on page-boundary keys) |


## **Fixes after Review**


I2 gap found in review: `flush()` read `nextRunId` but incremented it only after the rename, so a failure at `AFTER_RENAME` left the id unchanged and the next flush overwrote the existing run with `ATOMIC_MOVE` (measured as `run-1.sst` growing from 17 to 26 bytes). The new `flushAfterCrashDoesNotReuseTheCrashedFlushId` test in `LsmStoreRecoveryTest` failed before the fix and passes after it. The fix reserves the id before writing the `.tmp` with `long id = nextRunId++` and removes the trailing increment, so a retry after a partial flush targets a new run, and all 61 LSM tests pass.

## Scope fence (Week 2, shipped)

Week 2 shipped a correct but intentionally slow LSM: correctness proven by the model test, slowness measured as the baseline Week 3 will beat.

**In**

- `int` keys and `int` values (signed), matching the CS265 workload generator
- Memtable: `TreeMap<Integer, Entry>` where `Entry` is a value or a tombstone
- SSTable v1: fixed-width 9-byte records (4-byte key, 4-byte value, 1-byte flag), sorted, plus a small footer (record count, magic number). Fixed width lets you binary-search the file directly with positional reads.
- API: `put`, `get`, `delete`, `range(lo, hi)`, `flush`, `close`, and `open(dir)` that rebuilds from existing run files
- A command runner that reads the CS265 DSL (`p`, `g`, `r`, `d`, `s`) from stdin or a file, so you can replay their test workloads
- Counters: runs probed and disk reads per get, bytes written per flush

**Out at Week 2** (several items move into Week 3 In below)

- Compaction or merging of runs
- Bloom filters per run and fence pointers. Building the 1-bit filter standalone is fine (Decision 4); wiring it into the LSM waits until Week 3.
- WAL and crash recovery of the memtable (Week 4)
- Concurrency, background flush threads, locks
- TCP server or client, the `l` binary load command, compression, block cache, mmap
- Generic key types, variable-length values, a skiplist memtable
- `IntHash` quality acceptance test: fill ratio and FPR vs theory on sequential keys 0..n. Tripwire: it must pass before any Week 3 Bloom graph is published (Decision 14).

## Scope fence (Week 3)

**In**

- Plain 1-bit Bloom filter per run (Decision 14: built once, sealed, 10 bits per key, k = 7), using `IntHash`. Its acceptance test (fill ratio and FPR vs theory) passes first.
- Fence pointers: first key of every 4 KB page (455 records) kept in memory per run
- `range` binary-searches to the page holding `lo`, then reads forward until `hi`
- Buffered run writes (one write per page or per file, not per 9-byte record)
- Leveling compaction: one run per level, size ratio 10 (level 1 holds up to 10k records, level 2 up to 100k, and so on). A merge cascades down when a level is over capacity.
- `MANIFEST` file and crash points inside compaction, like Week 2's `FlushCrashPoint`
- Rerun `LsmBaseline` with the same 100k sequential `put` workload, seed, and protocol, plus a write-amplification number (bytes written to disk ÷ bytes of user data). Structural checks that assumed 100 uncompacted runs must change.

**Out** (see [`PARKED.md`](PARKED.md))

- Tiering or lazy leveling as a second policy (stretch only if done by Thursday)
- Saving filters and fences inside the run file (rebuilding on open is fine at this size)
- Binary search inside a fenced page on `get` (Week 3 scans the page; see PARKED.md)
- Partial compaction (merging one file at a time instead of the whole level)
- Opening Week 2 directories without a manifest (start from a fresh directory)
- Background or concurrent compaction: compaction runs inline, inside the `put` that triggers it
- WAL (Week 4), the full CS265 `s` stats format, `r` with lo > hi
- Changes to the property test (`LsmStorePropertyTest`)