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

## Week 3 divergences (Phases 6-9)

Where the shipped code differs from the Week 3 playbook wording, and why. Each entry is a deliberate decision, not an unexplained drift.

**A. The Bloom filter is built in `SsTable.open` only.** R6 says "at merge time and again on open". Building in `open` covers both, because every run that is written is opened immediately afterwards: `flush` writes the run and calls `SsTable.open` on it, and `compactInto` writes the merged run and calls `SsTable.open` on it. No run reaches `get` without passing through `open` first. A second build during the write would produce a filter that is then thrown away, so the one build is also the cheaper choice. `SsTable.write` still returns `void` and the on-disk format is unchanged.

The cost is that `open` must read every record, because a filter needs every key including tombstones. `open` therefore changed from about one small read per page (for fences) to one bulk read of the records region that fills the fences and the filter in a single pass. That cost is paid at startup per listed run, and again on every flush and every compaction, since each one opens the file it just wrote. This is the honest reason `ingest100k` may not improve: compaction now reads back what it just wrote, where RocksDB appends the filter block during the write it was already doing.

**B. Compaction crash injection is a store field, not a method parameter.** The playbook said `compact(..., CompactionCrashPoint)`. There is no such call site: compaction runs inside `put`, through `flush` → `cascadeFrom` → `compactInto`, so a test has nowhere to pass the point. `LsmStore` holds `private CompactionCrashPoint compactionCrash = NEVER`, a package-private `injectCompactionCrash(point)` sets it, and `compactInto` calls `crashIf(point)` at each moment. `flush(FlushCrashPoint)` keeps its parameter because the test calls `flush` directly.

**C. `Manifest` exposes three plain steps instead of taking a crash point.** The playbook said to split the manifest write so "after manifest temp" and "after manifest fsync" can crash separately. The split lives in `Manifest` as `writeTmp`, `fsyncTmp`, and `renameTmp`, and the throws stay in `LsmStore`, so `Manifest` remains a format-only class and every crash point has one reason to exist. `compactInto` sequences the three calls with `crashIf` between them. `Manifest.write` remains as the one-call version, so `flush` and its crash points are unchanged.

**D. `AFTER_PARTIAL_DELETE_OLD` fires between the two old-file deletes, not after both.** A merge supersedes at most two files, the level's run and the target level's run. Crashing after both is the completed state, not a partial one. Placing the point between them is what makes the "subset deleted" case real: exactly one old file is gone and one remains when the process dies. Either delete order is correct once the manifest rename has happened; the invariant only constrains what comes before the rename.

**E. `readFully` loops until the buffer is full.** A bulk read of a large region can return short even when the file is intact, so one `channel.read` is no longer sufficient. The loop also serves the offset footer read, using `position + buffer.position()`.

**F. `lastGetRunsProbed` counts runs opened for disk.** A run skipped by the filter is not counted, so the counter keeps meaning "runs this `get` actually looked at" rather than "runs this `get` considered". The playbook asked for this choice to be made.

**G. Write amplification is defined as run-file bytes.** Bytes written to any `run-*.sst` file, records plus footer. MANIFEST bytes and directory metadata are excluded. `WA = bytesWrittenToRunFiles / (100_000 * 9)`. The same sentence goes into `LsmBaseline` and `week6-lsm/lsm-baseline.md`, so the code and the prose cannot disagree.

**H. The non-bottom I5 gap was closed by a test, not a code change.** `dropTombstones = target >= manifest.bottomLevel()` was already correct, but no test reached it, because every earlier case had level 2 as the bottom and so always took the drop path. The 110,000-put test reaches level 3, so a later merge into level 2 keeps its tombstone for the first time. The test arrives green; its redness is supplied by planting `dropTombstones = true` (Phase 8). "Gap closed" here means coverage, not behaviour.

**I. Reserving the run id before writing was already done.** Phase 5 already used `long id = nextRunId++` ahead of the `.tmp` write, so Phase 6's "reserve the next run id before writing" needed no change. The flush version of the same bug was fixed earlier and is covered by `flushAfterCrashDoesNotReuseTheCrashedFlushId`.

**J. `InjectedCompactionCrash` is a new class.** It mirrors `InjectedFlushCrash`: a `RuntimeException` whose message names the point. It exists so a compaction crash test can assert on the exception type the way the flush tests do, and so the two injection paths stay separate and readable.

## Phase 8 mutation gauntlet (plants, catchers, results)

Six throwaway edits. Each row lists the edit, the test that had to fail, and the failure message. Every edit was reverted. `.audit/lsm-week3.tsv` has the step log.

| Plant | Catching test | Result | What it proves |
| --- | --- | --- | --- |
| `Compaction.merge` writes older over newer | `CompactionTest.mergeKeepsTheNewerValueForADuplicateKey` | Red: `expected Value[value=20] but was Value[value=10]` | After compaction, a duplicate key still has the newer value. |
| `compactInto` always drops tombstones | `LsmStoreTest.aTombstoneMergingAboveTheBottomLevelKeepsHidingTheOlderValue` | Red: level two held null | A tombstone that has not reached the bottom level still hides the old value. |
| Bloom built from value keys only | `SsTableTest.mightContainIsTrueForEveryStoredKeyIncludingTombstones`, `LsmStoreTest.aTombstoneRunIsProbedAndNotSkippedByTheFilter` | Red on both: filter hid key 100; tombstone in level one no longer hides level two | `mightContain` must include tombstone keys, or `get` skips the run and resurrects a delete. |
| Delete old run files before manifest rename | `compactionCrashAfterManifestTmpReopensAsTheOldState`, `compactionCrashAfterManifestFsyncReopensAsTheOldState` | Red: `NoSuchFileException` in `LsmStore.open` | After a merge crash, `open` still finds every run file the manifest names. |
| Write MANIFEST in place (no `.tmp` then rename) | Same two crash tests after the reopen assertion was strengthened | Red: pre-compaction state still lists the merged run at level one | Reopen sees either the old manifest or the new one, never a torn file. |
| Fence search returns the page after the key | `FenceIndexTest.pageForReturnsThePageWhoseFirstKeyIsNotAfterTheKey`, five `SsTableTest` boundary tests | Red: `expected <0> but was <1>`; boundary keys return `Optional.empty` | A key on a page boundary still reads from the page that stores it. |

The MANIFEST plant exposed a weak test. The first gauntlet run stayed green because `assertCompactionCrashKeepsTheOldState` only checked run count and `get`/`range` answers. At that crash point, before and after compaction both look like one run with 11,000 records and the same answers. We added three checks on reopen: which level lists the run, how many records that run has, and how many `.sst` files sit on disk. With those checks, the plant turns red. Planting found a missing assertion, not a bug in the store.

## What this buys you

- A compacted key keeps the newer value. An older copy of the same key does not replace it.
- A delete stays deleted until its tombstone reaches the bottom level. Merging into a higher level does not bring the old value back.
- The Bloom filter holds tombstone keys. `get` still opens that run, so it cannot return a value that a delete already hid.
- A crash before the manifest rename leaves the old run files on disk. `open` still finds them.
- The live MANIFEST is the old file or the new file. A crash cannot leave a half-written MANIFEST as the file `open` reads.
- A key at a page edge is still found. Fence lookup does not skip the page that holds it.

All six plants are reverted, and the full `week6.lsm.*` suite is green at 112 tests with 0 failures.