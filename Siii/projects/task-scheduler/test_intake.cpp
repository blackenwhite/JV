#include <cstddef>
#include <iostream>

#include "intake.hpp"
#include "job_source.hpp"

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
  using namespace sched;

  // Checks that submit rejects an invalid task and leaves the store empty.
  {
    InMemoryJobSource src;
    Intake intake(src);
    Task bad;
    CHECK(!intake.submit(bad).has_value());
    CHECK(!src.pull_due(Clock::now()).has_value());
  }

  // Checks that submit persists a valid job that pull_due returns with the assigned id.
  {
    InMemoryJobSource src;
    Intake intake(src);
    Task t = make_immediate("intake-job", {std::byte{3}, std::byte{4}});
    t.retries = 2;
    auto id = intake.submit(t);
    CHECK(id.has_value());
    CHECK(*id != 0);
    auto claim = src.pull_due(Clock::now());
    CHECK(claim.has_value());
    CHECK(claim->task.id == *id);
    CHECK(claim->task.payload.name == "intake-job");
    CHECK(claim->task.payload.data.size() == 2);
    CHECK(claim->task.retries == 2);
  }

  if (failures != 0) {
    std::cerr << failures << " check(s) failed\n";
    return 1;
  }
  std::cout << "all intake checks passed\n";
  return 0;
}
