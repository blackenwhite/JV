Items that are not Week 3 work. Do not build these unless the decision log's Week 3 scope fence moves them to In.

| Gap | Why it is parked | When |
| --- | --- | --- |
| Tiering or lazy leveling as a second compaction policy | Week 3 is leveling only: one run per level, size ratio 10. A second policy would split tests and the crash story. | Stretch only if leveling, Bloom, fences, and I3 are done by Thursday |
| Saving Bloom filters and fence pointers inside the run file | R6 rebuilds both from the run's keys on flush/merge and on open. A new file format is extra surface for crash tests this week. | Later, if open cost on large runs shows up in the baseline |
| Binary search inside a fenced page on `get` | Week 3 `get` uses fences, then a linear scan of that page, same shape as `range`. Inner binary search would cut 9-byte `lastDiskReads` and would not change I1 answers. It is a later speed tweak, not this week's fence work. | Later, if `get` disk-read counts on large runs still look high after fences |
| Partial compaction (merge one file at a time) | Leveling here has one run per level, so a merge already rewrites that whole level. | If a later week allows more than one run per level |
| Opening a Week 2 directory that has run files and no `MANIFEST` | R4 says the manifest is the truth. A compatibility path would keep filename-order recover (R3) alive next to R4. | Not planned. Week 3 tests use a fresh directory. |
| Background or concurrent compaction | Compaction runs inline inside the `put` (or `delete`) that overflows a level. Threads and locks are still out. | Not before a later concurrency week |
| WAL and crash recovery of the memtable | A crash still loses unflushed memtable keys. That is Week 4. | Week 4 |
| Full CS265 `s` stats format | Week 2 counters stay: runs probed, disk reads per get, bytes written. Write amplification is an extra baseline number, not the CS265 `s` line. | If a CS265 workload file is replayed later |
| `range` with lo > hi | The store still throws `IllegalArgumentException`. The property test already covers that case. | Not planned |
| Changes to `LsmStorePropertyTest` | I1 for compaction uses a new compaction model test. The seeded property test stays as Week 2 wrote it. | Not this week |

Week 1 Bloom carry-over that Week 3 still owes (from `week6/bloom/PARKED.md`):

- Plain 1-bit `BloomFilter` (Decision 14), not the counting filter
- `IntHash` (Decisions 12 and 13)
- `IntHash` fill-ratio and FPR-vs-theory test on sequential keys 0..n (Decision 15). This test must pass before any Week 3 Bloom graph is published.
