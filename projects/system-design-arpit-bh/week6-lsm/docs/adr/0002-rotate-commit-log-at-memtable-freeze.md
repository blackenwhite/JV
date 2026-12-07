# Rotate the commit log at memtable freeze

## Status

Accepted design. Implementation is present; automated verification is pending.

This note locks Shape A for the hang in `closeFailsWhenFlushShortensWalDuringHeldForce`. It sits next to [0001-acknowledge-writes-after-a-shared-force](0001-acknowledge-writes-after-a-shared-force.md) and keeps that ADR's durability rules.

## Problem

`SyncGroup.end` captured a byte offset before `writeLock.wait()`. While the force was parked, `CommitLog.dropThrough` truncated the single WAL to zero and rewrote the tail. The stale `end` became impossible. The next `dropThrough` threw `wal prefix past the appended log` before `frozen` cleared. `runFlusher` returned on that `IOException`, and `close` waited forever in `awaitFrozenCleared`. All puts had already returned.

Truncating one shared file under a held force is the bug. Sealing that file at freeze, and pruning sealed files only after MANIFEST covers them, is the fix.

## Decision

Rotate the commit log when a memtable freezes (Cassandra-style segments). Replay sealed segments until a MANIFEST `walFloor` covers them. Retire afterward. Do not keep a single WAL with an opaque prefix (Shape B is rejected).

## Settled decisions

1. No lucky gap. Set `sealRequested` under `writeLock`. `acknowledge` waits before append while it is set, same as a full memtable. The open group finishes on the current file. The flusher switches files after that. A group does not span two files.
2. One live writer per directory. Narrow reading is allowed. A second `LsmStore.open` in durability tests is recovery after a fake crash. The first object must not append or seal a file that recovery may append to. Retiring an already-replayed generation is harmless. There is no directory-lifetime lock and no second-open detection.
3. A position names its file (`WalPosition{generation, offset}`). `retire` deletes a sealed file only when no unflushed record points at it. MANIFEST records that floor. A failed flush does not delete the file.
4. `retire` and `pruneThrough` are idempotent. A missing generation file is success. Fail only if that generation is still current, or an open group has not forced it yet.
5. Shape B is rejected. File rotation is the fix.
6. Forced length names the live generation. `WAL.forced` is `{generation, length}`. A reset of a directory-wide length to `0` is rejected.
7. `sealRequested` means only “this freeze call is sealing.” Clear it in a `finally` under `writeLock`, success or failure, and `notifyAll`. A failed `sealCurrent` must not leave writers parked. Propagate the exception to the freeze caller. Do not swap memtables on that path. `sealCurrent` itself must leave disk state a later call can finish from current files (idempotent / recoverable), matching `retire` / `pruneThrough`.

## ADR 0001 rules that stay

- `put` returns after the shared force, before flush.
- `open` replays only finished forces.
- A record leaves the log only after MANIFEST names the frozen memtable that holds it.
- A record on the fresh memtable stays in the log (the new live file).
- A failed flush keeps the returned write.
- `close` waits for the background flush, then flushes the active memtable.

## `walFloor` sentinel

`-1` means no generation is covered by a run. Generations start at `0`. Keep `WAL.0`. Keep prune as delete sealed logs with generation `≤ floor`.

### Why not default `0`

If missing `walFloor` defaults to `0`, and the first seal is `WAL.0`, then `pruneThrough ≤ floor` deletes `WAL.0` after seal and before `writeRun` publishes the run. Recovery then loses returned puts that lived only in that sealed file.

### Carry the floor through every Manifest construction

Today `withRun` (`Manifest.java` about line 81), `withoutLevel` (about 87), `parse` (about 126), and `empty` (about 56) all go through the two-arg constructor at about line 28. If that constructor invents `walFloor = 0`, every derived manifest silently resets the floor and the next flush can delete `WAL.0`.

Required shape:

- Private three-arg constructor `(nextRunId, runIdByLevel, walFloor)`.
- Public two-arg constructor delegates with `walFloor = -1` (not `0`).
- `empty()` yields floor `-1`.
- `withRun` / `withoutLevel` / `parse` carry `this.walFloor` (or the parsed floor) through the three-arg constructor.
- Add `withWalFloor(long floor)` that returns a new manifest with a monotone floor (`newFloor >= this.walFloor`, and never below `-1`).

### Parse before the level-row loop

`LEVEL_RUN` is `(\d+) (\d+)`. A line `walFloor -1` would hit `bad level line` today. Add a separate pattern `walFloor (-?\d+)` and handle it ahead of the row matcher. An absent line yields `-1`, so MANIFEST files written by today's code stay readable.

### Publish floor in the same `Manifest.write` as the run

In `writeRun`, immediately before today's `Manifest.write` at about line 451:

```text
manifest = manifest.withRun(FLUSH_LEVEL, id).withWalFloor(sealGeneration);
Manifest.write(directory, manifest);
```

The floor must never lead the run name on disk. Today's order already is fsync run → rename run → write MANIFEST. No new crash point is introduced. `finishFrozen` retires the sealed generation only after that write.

## Forced length is per live generation

`WAL.forced` is two longs: `{generation, length}`. It names the live file it belongs to. Sealed files were forced before rename, so replay them to whole length and do not read the sidecar for them.

On recover of the live file:

- 16-byte sidecar whose generation equals the live generation: forced length is that length.
- 8-byte sidecar (today's format): treat as generation `0`, so a directory that has not rotated still replays.
- Missing file, any other size, or generation ≠ live generation: forced length is `0`.

Then replay `min(fileSize, forcedLength)` and truncate only that file's tail.

`forceThrough` writes the 16-byte form for the current live generation.

### Why not reset a directory-wide length to `0`

A single untagged number cannot change at the same time as the file identity.

- Reset after rename, then crash: the sidecar still has the old large length. Recovery treats the new file's unforced tail as durable.
- Reset before rename, then crash: the sidecar says `0` while the live file is still the old WAL. Recovery truncates acknowledged writes.

Leave the sidecar alone in `sealCurrent`. After rename it still names the old generation. Recovery then treats the new live file's forced length as `0` until the next `forceThrough`.

## Types and call sketch

`CommitLog` becomes a segment registry:

- `WalPosition { generation, offset }`
- `Seal { generation }`
- `sealCurrent` forces before rename, then opens a fresh live `WAL`. It does not rewrite `WAL.forced`.
- `WAL.forced` is `{generation, length}` for the live file only
- `retire` → `pruneThrough`
- `open(directory, walFloor)`
- `replayInto`

`LsmStore`:

- `sealRequested`, `frozenSeal`
- `SyncGroup.end` is a `WalPosition`
- `freezeActiveLocked` seals, then swaps memtables
- `finishFrozen` retires after `writeRun`

Locks stay `CommitLog` monitor, `writeLock`, `flushIo`, `directoryLock`. Order is `writeLock` → `CommitLog`, then `flushIo` → `directoryLock` outside `writeLock`. No new lock.

### `freezeActiveLocked`

Under `writeLock`:

1. Set `sealRequested = true` and `notifyAll`.
2. `try`:
   1. While `openGroup != null`, `writeLock.wait()`.
   2. `seal = log.sealCurrent()` (force, rename live `WAL` to `WAL.<gen>`, open new live `WAL`, bump live generation). Do not rewrite `WAL.forced`.
   3. `frozen = active`, `frozenSeal = seal`, `active = new Memtable()`, `flushPending = false`.
3. `finally`: set `sealRequested = false` and `notifyAll`.

If `sealCurrent` throws, do not run the memtable swap. Writers wake with the prior live file and prior `active` still in place. The freeze caller surfaces the failure the same way `finishGroup` uses `markFailed` and a failed flush uses `restoreFrozen`: fail the path, do not hang.

Verify with an injected failure after `sealRequested` is set: freeze throws, a later `put` returns or fails cleanly (does not block forever), and `sealRequested` is false afterward.

### Replay on recover

1. Read MANIFEST (floor defaults to `-1` when absent).
2. `CommitLog.open(directory, walFloor)`.
3. `pruneThrough` deletes sealed files with generation `≤ floor`.
4. `replayInto` in ascending generation order. Sealed files replay to whole length. The current live file replays to `min(fileSize, forcedLength)` using the generation-tagged sidecar above, and truncates only that file's tail.

## Test change

Keep the test. Fix the wait. Do not delete the test.

### What stays (behavior)

The scenario and the end asserts stay:

1. Hold the next flush, fill the memtable, wait until freeze has run under the hold.
2. Hold the next WAL force, park two puts in that force.
3. Release the flush, then wait until that flush has **published** while the force is still held (see wait below).
4. Release the force, wait for the two puts to return.
5. `assertTimeoutPreemptively` on `close` (no hang).
6. Reopen and assert keys `1000`, `1001`, and `0`.

Those asserts pin ADR 0001: `close` waits for the background flush, and a returned write survives. This is still the only durability test that pairs held flush, held force, and a timed `close`.

Rename the method away from `...ShortensWal...` when the wait no longer means shorten (for example `closeSurvivesFlushDuringHeldForce`).

### What goes (one-file wait)

Drop the baseline-and-shrink wait (`walSize() < appendedBeforeShorten`).

Also drop this rejected replacement:

```text
long sizeAtFreeze = walSize(); // Shape A: 0; one-file today: 9000
awaitCondition(
    () -> sizeAtFreeze == 0 && walSize() == 2L * RecordFormat.RECORD_BYTES,
    ...);
```

Under Shape A that predicate is already true after seal plus the two appends, before flush or retire, while sealed `WAL.0` can still exist. It does not prove flush finished under the held force.

### Locked wait after `releaseFlush()`

Wait for a signal that means the frozen flush published while the force is still held. Prefer, in order:

1. Required: `Files.notExists(directory.resolve("WAL.0"))` after a successful flush (retire ran). Not optional.
2. Or MANIFEST shows the new run / `walFloor >= 0` for that sealed generation.
3. Or a small test hook such as `flushesCompleted()` / frozen cleared once.

Do not use live `walSize() == 2 * RECORD_BYTES` as the overlap wait.

### Red on today's one-file store

While Shape A is unimplemented, the test must still fail for a reason that matches missing rotation. Prefer: at freeze under the held flush, assert that sealed `WAL.0` appears (or that the chosen publish signal can become true only after rotation). Today's single `WAL` never creates `WAL.0`, so the wait after `releaseFlush()` cannot see retire of that generation. Keep the close and reopen asserts unchanged so a wrong Shape A that hangs or drops puts still fails the same way.

## Files to touch when implementing

- `CommitLog.java`
- `LsmStore.java`
- `Manifest.java`
- this ADR
- the durability test wait and method name above

## Open after grill (not locked here)

None. The grill wait hole (predicate true after seal-and-tail, before flush or retire) is locked in **Test change** above: keep the test, require a publish/retire signal, reject `sizeAtFreeze == 0 && walSize == 2 * RECORD_BYTES`.
