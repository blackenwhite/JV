# Acknowledge a write after a shared log force

A `put` or `delete` that has returned is still only in the memtable, so a crash drops it. A **returned write** has to survive a process kill and a power loss. The call returns after its **sync group** is forced and one applier has written the record into the memtable. The flush is not part of that return. Cassandra's batch commit log is the model for the shared force. Applying the memtable before the force is not.

## Considered options

- **Periodic sync.** Cassandra can return before `fsync` and lose the last window on power loss. This store already calls `force(true)` before a run counts. A returned write has to meet the same guarantee.
- **One force per call.** This survives a crash. It is a poor fit once many calls are inside `put` at once, because each call waits for its own force.
- **Update the memtable, then force.** A crash still drops the heap, so a single thread would be fine. A concurrent `get` could see a write that a power loss then erases. The force comes first, so a record in the memtable is already durable.
- **Flush on the `put` thread.** Today a full memtable does this before `put` returns. Durability comes from the log force, so the caller would wait for a run to be written even though it does not need one. Flush and compaction move to one background thread.

## Consequences

- The group is forced about 2 milliseconds after its first record is appended. Every record appended before that force is in the group. A later record waits for the next group.
- One applier writes the group in log order. The later append of the same key is the one a later read sees. The other write calls wait for their own apply, then return.
- A failed append fails that call only. A failed force fails the whole group, and nothing from that group is applied. Callers may retry.
- A `get` may run during writes. It looks at the active memtable, then the frozen one, then runs. It does not see an **unforced record**. Many gets may run at once. They do not take a lock that waits out the force.
- A `range` first copies the active and frozen memtables, keeping the newest entry for each key, then merges the runs. The copy does not wait for the force.
- The live memtable has to accept one applier and many readers. A `TreeMap` does not. A concurrent skip list does. The flush does not scan that live map. It freezes the current memtable and leaves new applies on a fresh one.
- Only one memtable is frozen at a time. When the fresh one is already at 1000 records, a new `put` or `delete` waits before it appends. It then joins a group as usual.
- A failed flush tries again. It does not undo a returned write. When the active memtable is full, new applies wait.
- `open` replays only records covered by a completed force, tombstones included. The log drops a record only after the frozen memtable that holds it is named in `MANIFEST`. A record applied on the fresh memtable stays in the log.
- `close` runs after the write calls have returned. It waits for the background flush, then flushes the active memtable.
- One hundred overlapping writes call this same store. They are not a second database.
