# Decisions

## Job source for the job puller (Step 5) — Postgres-backed

- **Date:** 2026-12-14
- **Status:** Accepted; to be implemented in Step 5 (job puller)
- **Scope:** `Siii/projects/task-scheduler`

### Context

The scheduler currently keeps jobs only in an in-memory `std::priority_queue`
(the short-term to-do tray of soon-to-run jobs). It is not durable and is
rebuilt from nothing on restart.

A real scheduler keeps jobs in a durable store so jobs survive crashes and
restarts. The user asked for a Postgres table as the backing store for jobs.

### Decision

The job puller in Step 5 will pull jobs from a **Postgres-backed source**.

The scheduler and puller will depend only on a job-source interface
("give me the next job that is due and not yet claimed"), never on Postgres
directly. Postgres is the implementation behind that interface.

The in-memory queue remains the pedagogical and test source; the Postgres
source is the real one. Both satisfy the same interface so the scheduler
code does not change between them.

### Consequences

- Step 5 introduces a job-source seam. Postgres lives behind it.
- Durable storage (survives restart, crash recovery, claiming/locking due
  jobs) becomes available at the puller boundary.
- Steps 1–4 stay dependency-free (no Docker, no database service) while the
  scheduling logic is learned.
- Tests for the scheduler itself remain deterministic and in-memory; tests
  for the Postgres source require a running database and are kept separate.
- Requires a Postgres client dependency (e.g. libpq or a header-only client)
  and a schema for the jobs table, to be defined in Step 5.

## Bridging steady time to wall time (`wall_of`) — 2026-12-15

- **Date:** 2026-12-15
- **Status:** Fixed
- **Scope:** `Siii/projects/task-scheduler/cron.cpp`

### Context

Cron is calendar-based, but the scheduler runs on `steady_clock` so tests stay
monotonic. `wall_of(now)` maps an injected `steady_clock` time onto
`system_clock` so the cron search can run against real calendar dates.

### Problem

`std::chrono::system_clock::now() + (now - Clock::now())` failed to compile on
macOS. There, `system_clock::duration` is microseconds and
`steady_clock::duration` is nanoseconds. The sum produced a nanosecond
`system_clock::time_point`, which cannot implicitly narrow back to the
microsecond `system_clock::time_point` the function returns.

### Decision

Convert the steady offset into the system clock's own duration explicitly:

```cpp
std::chrono::system_clock::time_point wall_of(TimePoint now) {
  using namespace std::chrono;
  auto offset = duration_cast<system_clock::duration>(now - Clock::now());
  return system_clock::now() + offset;
}
```

### Consequences

- Clock units line up exactly, so the function compiles on macOS and Linux.
- The conversion is explicit, recording that the precision change is intended.

## Execution is simulated work, not real processes — 2026-12-15

- **Date:** 2026-12-15
- **Status:** Accepted
- **Scope:** `Siii/projects/task-scheduler` (Step 4 executor and all later steps)

### Context

The exercise teaches scheduling, pulling, fault tolerance, economics, alerts,
and rebalance. Actually running a task is not the learning target.

### Decision

The executor will simulate work by sleeping for a short random duration. No
child processes, containers, or Docker. It sits behind an `Executor` interface
so a real implementation can replace the simulated one later without changing
the scheduler or the puller.

### Consequences

- Step 4 builds an in-process `SimulatedExecutor` with a seeded random delay.
- Tests use a zero-delay or recording executor so they stay fast and deterministic.
- Step 7 measures the simulated executor: throughput and latency reflect the
  sleep distribution, not real computation.
- Steps 5–10 depend on the `Executor` interface only.

## Postgres is the source of truth (realignment) — 2026-12-15

- **Date:** 2026-12-15
- **Status:** Accepted. R1, R2, R3, Step 8, and Step 9 done. Step 10 is intentionally skipped.
- **Scope:** `Siii/projects/task-scheduler` (production path after Step 6)

### Context

Steps 1–6 taught the scheduler, cron, simulated executor, job-source seam,
retries, and dead-lettering. The default demo and Step 7 economics used
`InMemoryJobSource`. Jobs lived in a process-local vector and vanished on
exit.

A real scheduler must keep every durable job in a database. The user rejected
in-memory as the production store. They also rejected any Postgres that is
not Docker. Job *execution* stays simulated in-process (see the executor
decision above). Docker is required for the database only.

### Decision

Postgres is the source of truth for all jobs on the production path.

- Callers create a job through one public C++ method, `submit(Task)`. It
  validates, then inserts into the `jobs` table. HTTP is out of scope until
  asked for.
- `enqueue` belongs on the `JobSource` interface. `InMemoryJobSource` and
  `PostgresJobSource` both implement it.
- Durable state (submit, claim, ack, retry, dead-letter) is written to
  Postgres. After a crash, pending jobs are still in the table.
- `InMemoryJobSource` remains for unit tests and the early MVP steps only.
- The in-memory `Scheduler` priority queue may hold jobs already pulled from
  Postgres. It is a short-term tray, not the store. A restart rebuilds it by
  pulling from Postgres again.
- Unit tech economics (throughput and simulated latency) runs on the
  Postgres pull path. The numbers are simulated executor sleep plus Postgres
  round trips, not real task CPU.
- Postgres runs only in Docker. The process connects with `SCHED_PG_DSN`.
  Do not put credentials in source files. Homebrew, Postgres.app, and other
  non-Docker Postgres installs are out of scope.

This supersedes the Step 5 consequence that treated in-memory as the
production pedagogical source, and the earlier guess that Docker for
Postgres was optional.

### Consequences

- R1. Done. `enqueue` is on `JobSource`. `Intake::submit` is the product
  write. Same-process proof: `pg-submit` (test) and `postgres-job` (demo)
  landed in `jobs` and were pulled, then acked to `done`. Restart was
  deferred to R2, not unfinished R1 typing.
- R2. Done. `scheduler_demo submit-pending` then a new process
  `pull-pending` claimed the same row from Postgres. Live proof 2026-12-15:
  `id=10`, `name=restart-job`, retries 4, payload `0a`; `SELECT` showed
  `pending` after process 1 exited, `running` after process 2 `pull_due`.
  Default no-arg demo stays in-memory (recover/doomed/memory). Optional
  leftover: `JobPuller` on Postgres, claimed jobs on the `Scheduler` queue.
- R3. Done. 2026-12-15: `scheduler_demo economics` submitted jobs 16–20
  (`econ-job`), `JobPuller::run_once` pulled 5 / ok 5, printed
  `units=5 wall_us=20331 mean_us=2456 p50_us=2511 p99_us=2512
  units_per_second=245.926`. `SELECT` showed those five rows `done`,
  payload `0b`. Throughput is sequential 2 ms simulated sleep plus
  Postgres claim/ack, not task CPU. Formula `unit_economics` and a
  green `ctest` are not this proof.
- Step 8 uses this Postgres worker for induced failures and SLA alerts, not
  `InMemoryJobSource`.
- Step 9 uses this Postgres worker for lease-expiry recovery and multiple
  workers. Step 10 autoscaling is optional and intentionally skipped.
- In-memory puller and retry tests stay. They do not need Docker.
- Postgres tests and the production demo require Docker Compose (or
  equivalent) for Postgres and a `SCHED_PG_DSN` that points at that
  container.


## Job puller should be as fault tolerant as possible — 2026-12-15

- **Status:** Accepted intent. Partially implemented in Step 9.
- **Scope:** `JobPuller` and the Postgres claim/lease path.

### Decision

Make the job puller as fault tolerant as the exercise allows. It retries when
`execute` returns failure (backoff, release, dead-letter, claim tokens), and
Step 9 reclaims a Postgres job after its lease expires.

Step 9 now reclaims expired `running` jobs, assigns a new claim token, and
rejects mutations made with the old token. A worker that continues after its
lease expires can still duplicate execution, so this is recovery rather than
exactly-once execution.

The following limitations remain:

- A hung executor is not detected because SLA measurement runs only after
  `execute()` returns. Left as-is on 2026-12-16. An in-process watcher was
  considered and skipped. The mitigation is the existing 30 second lease plus
  another worker process: `pull_due` reclaims the row, and the stale token
  cannot update it. This needs at least two worker processes, and the job may
  run twice. A supervisor can kill and restart a process that stays stuck. The
  OS leaves a waiting process alive.
- There is no heartbeat or lease renewal.
- A successful execution followed by a failed `ack()` is counted as a
  successful execution, and the row stays `running`. Known issue, accepted
  until further notice (2026-12-16). The first result is discarded. After the
  lease expires, about 30 seconds, `pull_due` reclaims that row and another
  worker runs the job again. That second run is how the job still gets done.
  The same worker does not retry the acknowledgement.
- Reclaiming an expired lease can repeat work when the original worker
  continues running.
- SLA alerts are stored in memory and printed locally. They are not delivered
  to an external alerting system.

## Callouts / known issues after step 7 — 2026-12-16

- **Date:** 2026-12-16
- **Status:** Recorded. Not a code change.
- **Scope:** `Siii/projects/task-scheduler` after R3

- `scheduler_demo economics` and the Postgres test call `clear()`, which
  deletes every row in `jobs`. A disposable database is not required. This
  is a practice prototype.
- `succeeded` and economics `units` count a successful execution even when
  the later Postgres `ack` fails. Known issue, accepted until further notice
  (2026-12-16). The job still gets done: after the lease expires, another
  worker claims the `running` row and runs it again. The first result is
  discarded.
- A Postgres test without `SCHED_PG_DSN` skips. The verified Postgres run used
  the DSN and passed all 11 tests.
- `clear()` deletes every row in `jobs`, so the economics, SLA, and rebalance
  exercises are not safe for a shared production database.

## Step 8 and Step 9 verification — 2026-12-16

- **Status:** Complete. Step 10 is intentionally skipped.
- Step 8 built and passed its SLA unit test. The Postgres SLA demo submitted
  `sla-fail` and `sla-ok`, reported two alerts above the 1 ms limit, and
  produced one dead-lettered job and one acknowledged job.
- Step 9 built and passed the two-worker Postgres rebalance test. The test
  reclaimed an expired lease, rejected the old claim token, and acknowledged
  the replacement claim.
- The Postgres-enabled build and full test suite passed 11/11 tests with
  `SCHED_PG_DSN` set.

---
handoff at: /var/folders/gr/d5b8pgkj0ysgsng71m_wxzr00000gn/T/task-scheduler-handoff.md 