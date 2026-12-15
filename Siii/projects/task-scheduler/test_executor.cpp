#include <chrono>
#include <iostream>
#include <string>

#include "executor.hpp"
#include "scheduler.hpp"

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
  using namespace std::chrono;
  const TimePoint base{};

  // Checks that the simulated executor reports success and a non-negative elapsed time.
  {
    SimulatedExecutor ex(0, 0, 1);
    ExecResult r = ex.execute(make_immediate("zero", {}));
    CHECK(r.ok);
    CHECK(r.elapsed >= Duration::zero());
    CHECK(r.detail.find("zero") != std::string::npos);
  }

  // Checks that the simulated executor actually sleeps for at least the configured minimum.
  {
    SimulatedExecutor ex(5, 5, 2);
    auto start = Clock::now();
    ExecResult r = ex.execute(make_immediate("slow", {}));
    auto took = Clock::now() - start;
    CHECK(r.ok);
    CHECK(took >= milliseconds(4));
  }

  // Checks that the recording executor keeps every executed task in order and can be cleared.
  {
    RecordingExecutor ex;
    Task a = make_immediate("a", {});
    a.id = 1;
    Task b = make_immediate("b", {});
    b.id = 2;
    CHECK(ex.execute(a).ok);
    CHECK(ex.execute(b).ok);
    CHECK(ex.executed().size() == 2);
    CHECK(ex.executed()[0].payload.name == "a");
    CHECK(ex.executed()[1].payload.name == "b");
    ex.clear();
    CHECK(ex.executed().empty());
  }

  // Checks that the scheduler delivers each due task to the executor exactly once.
  {
    Scheduler s;
    RecordingExecutor ex;
    for (std::uint64_t id : {1u, 2u}) {
      Task t = make_immediate("job", {});
      t.id = id;
      CHECK(s.add(t, base));
    }
    auto run = [&](const Task& t) { (void)ex.execute(t); };
    CHECK(s.run_due(base, run) == 2);
    CHECK(ex.executed().size() == 2);
    CHECK(s.pending() == 0);
  }

  if (failures != 0) {
    std::cerr << failures << " check(s) failed\n";
    return 1;
  }
  std::cout << "all executor checks passed\n";
  return 0;
}
