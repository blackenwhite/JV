# Milestone 4 builder / verifier steps

## Parked: suite-wide cost of one force per write

**Noticed:** After returned writes append to the WAL and call `FileChannel.force(true)` before `put` / `delete` return, the full `week6.lsm.*` suite became far too slow to run as a routine check. Large tests issue 11k, 12k, and 110k+ puts. Each put now waits on a full sync. On macOS that is `F_FULLFSYNC`. Across the suite that is well over 100k syncs.

**Checked:** `LsmStoreDurabilityTest.returnedPutAndDeleteSurviveOpenWithoutFlush` still passes on its own (three writes, about 1s). The stall is the bulk tests, not a deadlock in that durability case.

**Decision:** Leave one force per returned write for this step. Do not optimize group commit, a 2ms sync window, or a cheaper force policy here. Park that work for a later step, when the shared-force design is implemented on purpose rather than as a test-speed patch.

**When to pick it up:** The next durability / concurrency steps that implement Cassandra-style sync groups, or any pass whose job is to make the full LSM suite runnable again in a few seconds.

## Tests that still expect the flush before the write returns

`put` and `delete` return after the sync group is applied. The background flush names the run later. These tests look at the disk, the manifest, or a crash on the calling thread before that flush has finished.

**Measured failures.** Both fail with `expected: <true> but was: <false>` because `run-1.sst` is not on disk when the 1,000th write returns.

- `LsmStoreTest.putTriggersFlushAtTheRecordLimit` (line 399)
- `LsmStoreTest.deleteCountsTowardsTheFlushLimit` (line 416)

`overwritesDoNotTriggerAFlush` passes. `LsmStorePropertyTest.randomOpsMatchATreeMap` passes. It calls `flush()` and stays under 1,000 records.

**Same gap, not re-run.** The check runs at the end of a put loop. There is no `flush()` or `close()` before it. The last full memtable is not in the manifest yet.

- `twelveThousandPutsLeaveOneRunAtLevelOneAndOneAtLevelTwo`. After 12,000 puts it expects one level-1 run and one level-2 run.
- `aSecondCascadeMergesIntoTheExistingLevelTwoRun`. After 12,000 puts it expects `runCount()` 2. After 22,000 it expects an empty level 1 and 22,000 records in level 2.
- `aCascadeLeavesOnlyTheRunFilesTheManifestLists`. After 11,000 puts it expects level 1 merged away and the disk to match the manifest.
- `bytesWrittenIncludesCompactionAndExceedsLiveFileSize`. After 11,000 puts it expects every flush plus the merged file in `bytesWritten()`, and only the merged file left on disk.
- `aMissingKeyThatTheFilterRejectsProbesNoRun`. After 12,000 puts it expects `runCount()` 2 before the filter checks.
- `aTombstoneRunIsProbedAndNotSkippedByTheFilter`. After 11,001 puts it expects key 0 in the level-2 run, then one probe to find the tombstone.

**Measured hang.** `everyListedRunStaysWithinItsLevelCapacity` did not finish. After about five minutes, `put` was waiting in `acknowledge` and no `lsm-flush` thread was alive. `runFlusher` returns on `IOException` and leaves `frozen` set, so later puts wait with nobody left to flush.

`aTombstoneMergingAboveTheBottomLevelKeepsHidingTheOlderValue` has the same shape (110,000 puts, then 11,000 more) and expects level 3 with no `flush()` call. If the loop returns, that level check fails. If the flusher has already exited, the loop waits.

**Compaction crash leaves the calling thread.** These expect `put` to throw `InjectedCompactionCrash`. The crash now happens on `lsm-flush`, and `publishFrozen` only catches `IOException`, so `assertThrows` does not see it.

- `compactionCrashAfterWriteTmpReopensAsTheOldState`
- `compactionCrashAfterFsyncReopensAsTheOldState`
- `compactionCrashAfterRenameReopensAsTheOldState`
- `compactionCrashAfterManifestTmpReopensAsTheOldState`
- `compactionCrashAfterManifestFsyncReopensAsTheOldState`
- `compactionCrashAfterManifestRenameReopensAsTheNewState`
- `compactionCrashAfterDeletingOneOldRunReopensAsTheNewState`

Flush-crash tests call `flush(crashPoint)` and still throw on the caller.

**Disabled.** `randomOpsAcrossCompactionsMatchATreeMap` is skipped. Its 300,000 puts have the same unfinished-flush problem if you enable it.
