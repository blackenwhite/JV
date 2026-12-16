#include <chrono>
#include <cstdlib>
#include <iostream>

#include "executor.hpp"
#include "job_puller.hpp"
#include "postgres_job_source.hpp"

#define CHECK(expr)                                                \
  do {                                                             \
    if (!(expr)) {                                                 \
      std::cerr << "FAIL line " << __LINE__ << ": " #expr << '\n'; \
      return 1;                                                    \
    }                                                              \
  } while (false)

int main() {
  using namespace sched;
  using namespace std::chrono;

  const char* dsn = std::getenv("SCHED_PG_DSN");
  if (!dsn || !*dsn) {
    std::cout << "rebalance test skipped: set SCHED_PG_DSN\n";
    return 77;
  }

  CHECK(PostgresJobSource::setup_schema(dsn));

  PostgresJobSource worker_a(dsn);
  PostgresJobSource worker_b(dsn);
  CHECK(worker_a.healthy());
  CHECK(worker_b.healthy());
  CHECK(worker_a.clear());

  // Checks that an expired claim moves to another worker and rejects the old token.
  {
    Task task = make_immediate("rebalance-expired", {});
    auto id = worker_a.enqueue(task, Clock::now());
    CHECK(id.has_value());

    const TimePoint now = Clock::now() + seconds(1);
    auto first = worker_a.pull_due(now);
    CHECK(first.has_value());
    CHECK(first->task.id == *id);

    CHECK(!worker_b.pull_due(now + seconds(29)).has_value());

    auto second = worker_b.pull_due(now + seconds(31));
    CHECK(second.has_value());
    CHECK(second->task.id == *id);
    CHECK(second->token != first->token);

    CHECK(!worker_a.ack(*first));
    CHECK(!worker_a.release(*first, now + seconds(32)));
    CHECK(!worker_a.dead_letter(*first));

    CHECK(worker_b.ack(*second));
    CHECK(!worker_a.pull_due(now + seconds(32)).has_value());
  }

  // Checks that two workers claim different available jobs.
  {
    Task first_task = make_immediate("rebalance-one", {});
    Task second_task = make_immediate("rebalance-two", {});

    auto first_id = worker_a.enqueue(first_task, Clock::now());
    auto second_id = worker_a.enqueue(second_task, Clock::now());
    CHECK(first_id.has_value());
    CHECK(second_id.has_value());
    CHECK(*first_id != *second_id);

    const TimePoint now = Clock::now() + seconds(1);
    auto first = worker_a.pull_due(now);
    auto second = worker_b.pull_due(now);

    CHECK(first.has_value());
    CHECK(second.has_value());
    CHECK(first->task.id != second->task.id);
    CHECK(worker_a.ack(*first));
    CHECK(worker_b.ack(*second));
  }

  // Checks that a puller executes and acknowledges a job after another worker's lease expires.
  {
    Task task = make_immediate("rebalance-puller", {});
    auto id = worker_a.enqueue(task, Clock::now());
    CHECK(id.has_value());

    const TimePoint now = Clock::now() + seconds(1);
    auto abandoned = worker_a.pull_due(now);
    CHECK(abandoned.has_value());
    CHECK(abandoned->task.id == *id);

    RecordingExecutor executor;
    JobPuller puller(worker_b, executor);
    auto batch = puller.run_once(now + seconds(31), 1);

    CHECK(batch.pulled == 1);
    CHECK(batch.succeeded == 1);
    CHECK(batch.acked == 1);
    CHECK(executor.executed().size() == 1);
    CHECK(executor.executed()[0].id == *id);
    CHECK(!worker_a.ack(*abandoned));
  }

  std::cout << "all rebalance checks passed\n";
  return 0;
}