#include <cstddef>
#include <cstdlib>
#include <iostream>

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

  // Checks that schema setup succeeds on a reachable database.
  CHECK(PostgresJobSource::setup_schema(dsn));

  PostgresJobSource src(dsn);

  // Checks that the connection is healthy and the table can be cleared.
  CHECK(src.healthy());
  CHECK(src.clear());

  // Checks that an enqueued job is claimed with its name, bytes, and retry budget intact.
  Task t = make_immediate("pg-job", {std::byte{1}, std::byte{2}});
  t.id = 123;
  t.retries = 2;
  CHECK(src.enqueue(t, Clock::now()));
  auto claim = src.pull_due(Clock::now());
  CHECK(claim.has_value());
  CHECK(claim->task.id == 123);
  CHECK(claim->task.payload.name == "pg-job");
  CHECK(claim->task.payload.data.size() == 2);
  CHECK(claim->task.retries == 2);

  // Checks that ack removes the job so a later pull finds nothing.
  CHECK(src.ack(*claim));
  CHECK(!src.pull_due(Clock::now()).has_value());

  if (failures != 0) {
    std::cerr << failures << " check(s) failed\n";
    return 1;
  }
  std::cout << "all postgres source checks passed\n";
  return 0;
}
