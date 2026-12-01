## Invariants

**I1 (priority 1): Model equivalence.** For any sequence of put, delete, get, range, flush, and close + reopen, every `get` and `range` returns exactly what a `TreeMap<Integer, Integer>` returns. Proved by a seeded property test (Checkpoint 2.3).

I1 is only as strong as its op generator. The generator must produce all of these:

- Overwrites of the same key, before and after a flush
- Deletes of present keys and of absent keys, followed by a flush
- `close()` + reopen mid-sequence (covers "close flushes" and run ordering by id)
- Negative keys, and `Integer.MIN_VALUE`, −1, 0, `MAX_VALUE` as both keys and values
- Ranges with lo ≥ hi and with edge-value bounds, compared against `model.subMap(lo, hi)`

**I2 (priority 2): Crash-safe flush.** If the process dies at any step of a flush, reopen shows either the old runs, or the old runs plus the complete new run. Never a partial run, and no existing run is changed. I1 can't catch this because it never crashes. Proved by failure injection (Checkpoint 1.4).

**Design rules that make I1 and I2 true** (implement these; the invariants test them)

1. **R1, newest wins:** `get` checks the memtable, then runs by descending id, and stops at the first value or tombstone. `range` merges all sources first, keeps the newest version per key, then drops tombstones.
2. **R2, tombstones are a flag:** a tombstone is marked with a flag byte, never a reserved value, so every int stays storable.
3. **R3, flush order:** write `.tmp` → fsync → rename → add to run list → clear memtable. `open()` deletes stray `.tmp` files and orders runs by the id in the file name.

**Mutation check: each planted bug must turn a test red**

| Planted bug | Breaks | Caught by |
| --- | --- | --- |
| Search runs oldest-first | R1 | I1 |
| Filter tombstones per source before the range merge | R1 | I1 |
| Drop tombstones during flush | R1 | I1 |
| Use `MIN_VALUE` as the tombstone marker | R2 | I1 |
| Order runs by `listFiles()` or mtime on open | R3 | I1 |
| Clear the memtable before the rename | R3 | I2 |


## **Fixes after Review**


I2 gap found in review: `flush()` read `nextRunId` but incremented it only after the rename, so a failure at `AFTER_RENAME` left the id unchanged and the next flush overwrote the existing run with `ATOMIC_MOVE` (measured as `run-1.sst` growing from 17 to 26 bytes). The new `flushAfterCrashDoesNotReuseTheCrashedFlushId` test in `LsmStoreRecoveryTest` failed before the fix and passes after it. The fix reserves the id before writing the `.tmp` with `long id = nextRunId++` and removes the trailing increment, so a retry after a partial flush targets a new run, and all 61 LSM tests pass.

## Scope fence

Week 2 ships a correct but intentionally slow LSM: correctness proven by the model test, slowness measured as the baseline Week 3 will beat.

**In**

- `int` keys and `int` values (signed), matching the CS265 workload generator
- Memtable: `TreeMap<Integer, Entry>` where `Entry` is a value or a tombstone
- SSTable v1: fixed-width 9-byte records (4-byte key, 4-byte value, 1-byte flag), sorted, plus a small footer (record count, magic number). Fixed width lets you binary-search the file directly with positional reads.
- API: `put`, `get`, `delete`, `range(lo, hi)`, `flush`, `close`, and `open(dir)` that rebuilds from existing run files
- A command runner that reads the CS265 DSL (`p`, `g`, `r`, `d`, `s`) from stdin or a file, so you can replay their test workloads
- Counters: runs probed and disk reads per get, bytes written per flush

**Out (write it in `PARKED.md` instead of building it)**

- Compaction or merging of runs (Week 3)
- Bloom filters per run and fence pointers (Week 3). Building the 1-bit filter standalone is fine (Decision 4); wiring it into the LSM waits.
- WAL and crash recovery of the memtable (Week 4)
- Concurrency, background flush threads, locks
- TCP server or client, the `l` binary load command, compression, block cache, mmap
- Generic key types, variable-length values, a skiplist memtable
- `IntHash` quality acceptance test: fill ratio and FPR vs theory on sequential keys 0..n. Tripwire: it must pass before any Week 3 Bloom graph is published (Decision 14).