# Task scheduler FAQ

## What is the source of truth?

Postgres is the source of truth on the production path. The `jobs` table
stores durable job state. The in-memory scheduler queue is only a temporary
queue for the current process.

## What does `Intake::submit(Task)` do?

`Intake::submit` validates a task, calculates its due time, and calls
`JobSource::enqueue`. It returns the store-assigned ID on success. It returns
no ID and writes nothing when validation or due-time calculation fails.

## What problem does the scheduler solve?

The scheduler keeps work until it is due, then records whether each run
succeeded, must retry later, or is dead. Postgres keeps submitted jobs after a
worker process exits.

## How does a job move through the system?

The caller creates a task and submits it. A due job moves from `pending` to
`running` when a worker claims it. A successful acknowledgement moves it to
`done`. A failed execution becomes `pending` again with a later due time while
retries remain. Otherwise it becomes `dead`.

## Which jobs run more than once?

Any job can retry after an execution failure while its retry budget remains.
Immediate and fixed-time jobs finish after one successful execution. The
Postgres worker also completes a successful cron job after one claim. Only the
in-memory `Scheduler` re-arms a cron task for its next matching time.

## What survives a process restart?

Postgres retains a job's name, payload, schedule, retry budget, attempt count,
and state. A new worker can claim a due `pending` or `ready` job. In-memory
queues disappear. A job already marked `running` is not reclaimed.

## What happens when execution succeeds but acknowledgement fails?

The work succeeded in the worker, but the row stays `running` with its claim
token and lease. `JobPuller` counts one successful execution and zero
acknowledgements. The attempt is not a durable completion.

## What do the economics numbers measure?

`units` counts successful executions. `mean`, `p50`, and `p99` describe the
simulated execution durations of those successful executions. `wall` measures
the whole `JobPuller::run_once` call. `units_per_second` is `units / wall`.

Wall time includes sequential Postgres claim and acknowledgement round trips,
execution time, and any failed work inside that puller run. It excludes job
submission time. The project simulates execution with sleep, so the numbers do
not measure real task CPU work.

## How do the economics numbers relate to durable completion?

If five executions succeed and two acknowledgements fail, there are five units
and five latency samples. The puller reports five successes and three
acknowledgements. The throughput uses five units divided by the full wall time,
although only three jobs are durably `done`.

## What does Step 8 do when a job exceeds its SLA?

`SlaExecutor` records an in-memory alert with the job ID and elapsed execution
time when `execute` returns a duration greater than the configured limit. The
demo prints the alert. The job still follows the normal acknowledge, retry, or
dead-letter path.

## What does Step 8 not do?

Step 8 does not detect a hung execution because `execute` never returns. It
does not include queue time, send notifications, change job priority, or
recover jobs after a worker crash.

## What data does a durable job record contain?

The `jobs` row contains an ID, name, kind, payload, due time, optional cron
expression, retry budget, attempt count, status, claim token, and lease time.

When a worker claims a job, it receives the task, the claim token, and the
current attempt count. The token must match for acknowledgement, retry
release, or dead-lettering, so a stale worker cannot change a newer claim.
