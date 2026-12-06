# LSM store

A single-process store of integer keys and integer values. Callers put, delete, get, and ask for a range.

## Language

**Returned write**:
A put or a delete that has returned to its caller. A **returned write** is still visible after a process kill or a power loss. A call that has not returned may be missing.
_Avoid_: acknowledged write, committed write

**Sync group**:
The writes that become durable together on one force. A read does not see a write until it is applied, and apply happens only after that force. A write is a **returned write** only after it is applied and the call has returned.
_Avoid_: batch, transaction

**Unforced record**:
A put or delete appended to the log whose **sync group** has not been forced. A read does not see an **unforced record**.
_Avoid_: commit-log buffer

**Tombstone**:
The mark a delete leaves on a key, so an older value for that key stays hidden. A returned delete is a **tombstone**.
_Avoid_: null, sentinel value
