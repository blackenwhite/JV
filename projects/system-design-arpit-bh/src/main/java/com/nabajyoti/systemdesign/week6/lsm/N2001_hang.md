# Why LsmWriteLoad sticks around 2001

`LsmWriteLoad` can print the speed line and then sit in `close()`. The puts have already returned. The hang is in the store, at the second full memtable.

`MEMTABLE_RECORD_LIMIT` is 1000. The store keeps two memtables: the one being flushed (`frozen`) and the one taking new puts (`active`). Writers can place 2000 records and return while a flush is still running. Put 2001 is the first put that needs a third memtable, so it waits until the flush frees a slot.

## What the reruns did

Same class, `LsmWriteLoad`, 100 threads.

| N | What happened |
| --- | --- |
| 1900, 3 runs | Speed line printed. `close()` then threw `wal prefix past the appended log`. |
| 2000, 3 runs | Two runs hung after the speed line. One threw the same exception from `close()`. |
| 2001, 3 runs | All three hung after the speed line. |

On a hang, the main thread was in `LsmStore.awaitFrozenCleared`. The `lsm-flush` thread was already gone.

A clean run is still possible. The 1900 run that printed `check=PASS` in about 159 ms is one of those. These reruns took about 250 to 280 ms, so writers were still active when the log was shortened. Same bug, different overlap.

## How the log position goes bad

A group of writers remembers a byte offset, then waits up to 2 ms (`WAL_GROUP_WINDOW_NANOS`). Each record is 9 bytes.

One instrumented N=2000 run showed this:

1. The group had appended through offset 11682. That is 1298 records.
2. The flush thread shortened the log while the group was in that wait. After the shorten, the log was 2682 bytes long (298 records). The durable end was 1800 (200 records).
3. The group woke up and called `CommitLog.forceThrough(11682)`. `forceThrough` stores that length when it is larger than the current durable end. It does not check that the length is still inside the log. The durable end became 11682.
4. The next flush read that durable end and called `dropThrough(11682)`. The log was only 9000 bytes long (1000 records). 11682 is past 9000, so `dropThrough` threw `wal prefix past the appended log`.

`finishFrozen` calls `dropThrough` before it sets `frozen` to null. The exception leaves `frozen` set.

## Why 2000 changes the symptom

`runFlusher` catches that `IOException` and returns. Nothing else clears `frozen`.

- Below 2000, the second memtable is not full. The background thread does not start a second flush. `close()` flushes the remainder on the main thread, hits the bad offset, and throws. The process ends. The harness prints `check=NOT_COMPLETED`.
- At 2000, the second memtable is full. After the first flush, `finishFrozen` sets `flushPending` because `active.size()` is at least 1000. The background thread starts the second flush, reads the bad durable end, and dies inside `dropThrough`. `close()` then calls `awaitFrozenCleared` and waits. The speed line is already printed. The check line never comes.
- 2001 hangs the same way once the bad offset exists. It is also the first count that can leave a writer blocked on a full `active` memtable while `frozen` is still set.

A run passes when the shorten happens while no group is inside the 2 ms wait. `forceThrough` then never stores an offset from before the shorten. Repeat 2000 and the next run can still stick after the speed line.


---




## What is wrong

A writer remembers a byte position in the log, then lets go of the lock for up to 2 ms. During that wait the flush cuts the front off the log. The writer wakes up and stores the old position as the durable end. That position is past the end of the shorter log. The next flush tries to cut up to it, throws `wal prefix past the appended log`, and the flush thread exits while `frozen` is still set. `close()` then waits in `awaitFrozenCleared` and never returns.

All 2001 puts had already returned. The process sticks in `close()`, not in put 2001.

## Proof

* **The failure is reliable.** Seven runs of `LsmWriteLoad` at N=2001 failed 7/7. Five hung. The main thread was in `LsmStore.awaitFrozenCleared` (`LsmStore.java:775`), called from `close` (`LsmStore.java:319`). The `lsm-flush` thread was already gone. The other two exited with `wal prefix past the appended log` from `CommitLog.dropThrough` (`CommitLog.java:114`) during `close`.
* **The bad number is stored in one place.** In the traced run the group had appended through offset 11682. The flush shortened the log to 2682 bytes while that group was waiting. `forceThrough(11682)` then ran with `appendedLength` already 2682. `forceThrough` stores `length` whenever it is larger than `forcedLength` (`CommitLog.java:73-76`). It does not check `appendedLength`. The caller passes `group.end`, captured before that wait (`LsmStore.java:137-139`). The wait is `writeLock.wait` inside `awaitGroupWindow` (`LsmStore.java:169`), so the flush can take the lock and shorten the log.
* **That stored number kills the flusher.** The next flush read 11682 as its prefix and called `dropThrough`. The log was only 9009 bytes, so `dropThrough` threw. `finishFrozen` calls `dropThrough` before it clears `frozen` (`LsmStore.java:740-743`). `runFlusher` catches the `IOException` and returns (`LsmStore.java:677-678`). Nothing else clears `frozen`, so `close()` waits forever.
* **Removing that one store removes the failure.** On a scratch copy, `forceThrough` returned immediately when `length > appendedLength`. Five runs at N=2001 passed 5/5 (`check=PASS`, 2001 keys, 0 mismatches). The unmodified code had failed 7/7.

The exact byte counts in `N2001_hang.md` (1800, 9000) were one run's numbers. Live runs use the same shape with different group boundaries. `flushPending` was set by `finishGroup` when the active memtable refilled, not by the first `finishFrozen`.

The early return was only the test of the cause. It skipped the sync as well as the bad store. A passing load check does not make that the fix.
