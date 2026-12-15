#include <chrono>
#include <cstddef>
#include <cstdlib>
#include <iostream>

#include "economics.hpp"
#include "executor.hpp"
#include "intake.hpp"
#include "job_puller.hpp"
#include "postgres_job_source.hpp"

namespace {
int failures = 0;

#define CHECK(expr)                                                \
  do {                                                             \
    if (!(expr)) {                                                 \
      std::cerr << "FAIL line " << __LINE__ << ": " #expr << '\n'; \
      ++failures;                                                  \
    }                                                              \
  } while (false)
}  // namespace

int main() {
  const char* dsn = std::getenv("SCHED_PG_DSN");
  if (!dsn) {
    std::cout << "postgres source test skipped (set SCHED_PG_DSN)\n";
    return 0;
  }
  using namespace sched;
  using namespace std::chrono;

  // Checks that schema setup succeeds on a reachable database.
  CHECK(PostgresJobSource::setup_schema(dsn));

  PostgresJobSource src(dsn);

  // Checks that the connection is healthy and the table can be cleared.
  CHECK(src.healthy());
  CHECK(src.clear());

  // Checks that an enqueued job is claimed with the store-assigned id, name, bytes, and retry budget intact.
  Task t = make_immediate("pg-job", {std::byte{1}, std::byte{2}});
  t.retries = 2;
  auto id = src.enqueue(t, Clock::now());
  CHECK(id.has_value());
  auto claim = src.pull_due(Clock::now());
  CHECK(claim.has_value());
  CHECK(claim->task.id == *id);
  CHECK(claim->task.payload.name == "pg-job");
  CHECK(claim->task.payload.data.size() == 2);
  CHECK(claim->task.payload.data[0] == std::byte{1});
  CHECK(claim->task.payload.data[1] == std::byte{2});
  CHECK(claim->task.retries == 2);

  // Checks that ack removes the job so a later pull finds nothing.
  CHECK(src.ack(*claim));
  CHECK(!src.pull_due(Clock::now()).has_value());

  // Checks that Intake::submit persists a job that pull_due claims with the returned id.
  CHECK(src.clear());
  Intake intake(src);
  Task via = make_immediate("pg-submit", {std::byte{9}});
  via.retries = 3;
  auto submitted = intake.submit(via);
  CHECK(submitted.has_value());
  auto pulled = src.pull_due(Clock::now());
  CHECK(pulled.has_value());
  CHECK(pulled->task.id == *submitted);
  CHECK(pulled->task.payload.name == "pg-submit");
  CHECK(pulled->task.retries == 3);
  CHECK(src.ack(*pulled));

  // Checks that JobPuller::run_once on Postgres records MeteredExecutor samples for submitted jobs.
  CHECK(src.clear());
  Intake econ_intake(src);
  for (int i = 0; i < 3; ++i) {
    Task econ = make_immediate("econ-job", {std::byte{11}});
    CHECK(econ_intake.submit(econ).has_value());
  }
  SimulatedExecutor sim(2, 2);
  MeteredExecutor metered(sim);
  JobPuller puller(src, metered);
  const auto wall_start = Clock::now();
  auto batch = puller.run_once(Clock::now(), 3);
  const auto wall = Clock::now() - wall_start;
  Economics e = summarize(metered.completed_costs(), wall);
  std::cout << "pg run_once units=" << e.units
            << " pulled=" << batch.pulled << " ok=" << batch.succeeded
            << " wall_us="
            << duration_cast<std::chrono::microseconds>(e.wall).count()
            << " mean_us="
            << duration_cast<std::chrono::microseconds>(e.mean).count()
            << " p50_us="
            << duration_cast<std::chrono::microseconds>(e.p50).count()
            << " p99_us="
            << duration_cast<std::chrono::microseconds>(e.p99).count()
            << " units_per_second=" << e.units_per_second << '\n';
  CHECK(batch.pulled == 3);
  CHECK(batch.succeeded == 3);
  CHECK(e.units == 3);
  CHECK(metered.completed_costs().size() == 3);
  CHECK(e.wall > Duration::zero());

  if (failures != 0) {
    std::cerr << failures << " check(s) failed\n";
    return 1;
  }
  std::cout << "all postgres source checks passed\n";
  return 0;
}
