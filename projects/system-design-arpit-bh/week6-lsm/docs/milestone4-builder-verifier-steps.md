# Milestone 4 builder / verifier steps

## Parked: suite-wide cost of one force per write

**Noticed:** After returned writes append to the WAL and call `FileChannel.force(true)` before `put` / `delete` return, the full `week6.lsm.*` suite became far too slow to run as a routine check. Large tests issue 11k, 12k, and 110k+ puts. Each put now waits on a full sync. On macOS that is `F_FULLFSYNC`. Across the suite that is well over 100k syncs.

**Checked:** `LsmStoreDurabilityTest.returnedPutAndDeleteSurviveOpenWithoutFlush` still passes on its own (three writes, about 1s). The stall is the bulk tests, not a deadlock in that durability case.

**Decision:** Leave one force per returned write for this step. Do not optimize group commit, a 2ms sync window, or a cheaper force policy here. Park that work for a later step, when the shared-force design is implemented on purpose rather than as a test-speed patch.

**When to pick it up:** The next durability / concurrency steps that implement Cassandra-style sync groups, or any pass whose job is to make the full LSM suite runnable again in a few seconds.
