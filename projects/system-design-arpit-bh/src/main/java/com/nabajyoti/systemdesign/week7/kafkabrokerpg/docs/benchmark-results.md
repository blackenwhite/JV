# Broker benchmark results

## Baseline

Measured on 2026-12-17 against PostgreSQL 17.12 in the local
`kafkabrokerpg-postgres` Docker container.

Command:

```bash
./gradlew :system-design-arpit-bh:brokerBenchmark --console=plain
```

The benchmark used this workload:

- Each operation had 3 warm-up runs and 5 measured runs.
- Each run used 100 records on one topic with 3 partitions.
- One client ran the workload. The benchmark used no concurrent workers or
  batching.
- Each key had 9 bytes (`key-00000`). Each value had 11 bytes
  (`value-00000`).
- The append test timed one `Broker.append` call per record.
- The read test inserted 100 records outside the timed region, then read each
  partition from offset 0.
- The end-to-end test timed the appends and reads together.
- Each measured run checked all 100 records through a new broker connection.

Latest measured batch:

| Operation | Median records/s | Range records/s | Aggregate p95 latency | Errors | Verified |
|---|---:|---:|---:|---:|---:|
| Append | 169.55 | 143.45–178.10 | 8.118 ms | 0 | 500/500 |
| Read | 4,211.10 | 4,037.56–4,892.44 | 8.724 ms | 0 | 500/500 |
| End-to-end | 131.11 | 128.33–134.28 | 8.675 ms | 0 | 500/500 |

An earlier valid five-run batch produced medians of 159.30 records/s for
append, 4,914.11 records/s for read, and 132.53 records/s end-to-end.
The two batches varied because the benchmark ran on a shared laptop. These
results do not show a performance improvement.

## PostgreSQL evidence

`pg_stat_database` counters were captured immediately before and after the
latest benchmark batch:

| Counter | Before | After | Delta |
|---|---:|---:|---:|
| Transactions committed | 34,424 | 45,135 | +10,711 |
| Rows inserted | 7,582 | 10,006 | +2,424 |
| Rows returned | 2,783,730 | 3,617,297 | +834,567 |
| Blocks read | 442 | 460 | +18 |
| Buffer hits | 3,821,880 | 5,055,886 | +1,234,006 |

The benchmark inserted 2,400 records and 24 topic rows across the three
phases and eight runs per phase. That matches the 2,424-row increase.

## Interpretation and limits

The likely limiter is the database round trip for each record. The append path
opens a JDBC connection, starts a transaction, locks the topic row, calculates
`MAX(log_offset)`, inserts one record, and commits. This explanation comes from
the implementation and agrees with the PostgreSQL transaction counters. It is
not a profiler result.

The read number measures three partition-batch reads that return 100 records.
It does not measure 100 independent one-record reads. This is a small,
single-client baseline for the learning prototype. It is not a production
capacity claim.
