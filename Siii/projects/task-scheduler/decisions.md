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


---
handoff at: /var/folders/gr/d5b8pgkj0ysgsng71m_wxzr00000gn/T/task-scheduler-handoff.md 