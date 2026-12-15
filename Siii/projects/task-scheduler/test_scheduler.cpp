#include <chrono>
#include <iostream>
#include <utility>
#include <vector>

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

  // Checks that an immediate task added at `now` runs when run_due is called at
  // that same time.
  {
    Scheduler s;
    Task t = make_immediate("now", {});
    t.id = 1;
    CHECK(s.add(t, base));
    std::vector<int> seen;
    CHECK(s.run_due(base, [&](const Task& x) {
      seen.push_back(static_cast<int>(x.id));
    }) == 1);
    CHECK(seen == std::vector<int>{1});
  }

  // Checks that a fixed-time task does not run before its due time.
  {
    Scheduler s;
    Task t = make_fixed("later", {}, base + seconds(10));
    t.id = 2;
    CHECK(s.add(t, base));
    int ran = 0;
    CHECK(s.run_due(base + seconds(9), [&](const Task&) { ++ran; }) == 0);
    CHECK(ran == 0);
    CHECK(s.pending() == 1);
  }

  // Checks that a fixed-time task runs exactly once at its due time and never
  // again.
  {
    Scheduler s;
    Task t = make_fixed("once", {}, base + seconds(10));
    t.id = 3;
    CHECK(s.add(t, base));
    int ran = 0;
    CHECK(s.run_due(base + seconds(10), [&](const Task&) { ++ran; }) == 1);
    CHECK(s.run_due(base + seconds(20), [&](const Task&) { ++ran; }) == 0);
    CHECK(ran == 1);
    CHECK(s.pending() == 0);
  }

  // Checks that an invalid task is rejected while a valid cron task is
  // accepted.
  {
    Scheduler s;
    Task bad = make_fixed("bad", {}, base);
    bad.payload.name.clear();
    CHECK(!s.add(bad, base));
    Task cron = make_cron("tick", {}, "* * * * *");
    CHECK(s.add(cron, base));
    CHECK(s.pending() == 1);
  }

  // Checks that due tasks are delivered in due-time order, earliest first.
  {
    Scheduler s;
    for (auto [id, sec] : {std::pair<int, int>{1, 30}, {2, 10}, {3, 20}}) {
      Task t = make_fixed("job", {}, base + seconds(sec));
      t.id = static_cast<std::uint64_t>(id);
      CHECK(s.add(t, base));
    }
    std::vector<int> seen;
    s.run_due(base + seconds(60),
              [&](const Task& x) { seen.push_back(static_cast<int>(x.id)); });
    CHECK(seen == (std::vector<int>{2, 3, 1}));
  }

  // Checks that the handler receives the task's name and payload bytes
  // unchanged.
  {
    Scheduler s;
    Task t = make_immediate("bytes", {std::byte{9}, std::byte{8}});
    t.id = 4;
    CHECK(s.add(t, base));
    s.run_due(base, [&](const Task& x) {
      CHECK(x.payload.name == "bytes");
      CHECK(x.payload.data.size() == 2);
      CHECK(x.payload.data[0] == std::byte{9});
    });
  }

  // Checks that a cron task waits for the next wall-clock minute, then runs once
  // and is re-armed for the following minute.
  {
    Scheduler s;
    Task t = make_cron("tick", {}, "* * * * *");
    t.id = 5;
    CHECK(s.add(t, base));
    int ran = 0;
    CHECK(s.run_due(base, [&](const Task&) { ++ran; }) == 0);
    CHECK(ran == 0);
    CHECK(s.pending() == 1);
    CHECK(s.run_due(base + seconds(60), [&](const Task&) { ++ran; }) == 1);
    CHECK(ran == 1);
    CHECK(s.pending() == 1);
    CHECK(s.run_due(base + seconds(121), [&](const Task&) { ++ran; }) == 1);
    CHECK(ran == 2);
    CHECK(s.pending() == 1);
  }

  // Checks that a cron task with an invalid expression is rejected by add.
  {
    Scheduler s;
    Task t = make_cron("bad", {}, "not a cron");
    CHECK(!s.add(t, base));
    CHECK(s.pending() == 0);
  }

  if (failures != 0) {
    std::cerr << failures << " check(s) failed\n";
    return 1;
  }
  std::cout << "all fixed-time checks passed\n";
  return 0;
}