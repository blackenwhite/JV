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
