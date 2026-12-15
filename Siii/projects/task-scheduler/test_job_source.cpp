#include <chrono>
#include <iostream>
#include <utility>
#include <vector>

#include "executor.hpp"
#include "job_puller.hpp"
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

class ScriptedExecutor : public sched::Executor {
 public:
  explicit ScriptedExecutor(std::vector<bool> results) : results_(std::move(results)) {}

  sched::ExecResult execute(const sched::Task&) override {
    bool ok = true;
    if (!results_.empty()) {
      ok = results_[index_ < results_.size() ? index_ : results_.size() - 1];
    }
    ++index_;
    return sched::ExecResult{ok, sched::Duration::zero(), ok ? "ok" : "fail"};
  }

 private:
  std::vector<bool> results_;
  std::size_t index_{0};
};
}  // namespace

int main() {
  using namespace sched;
  using namespace std::chrono;
  const TimePoint base{};

  // Checks that pull_due returns only jobs whose due time has arrived.
  {
    InMemoryJobSource src;
    Task early = make_immediate("early", {});
    early.id = 1;
    Task late = make_immediate("late", {});
    late.id = 2;
    CHECK(src.enqueue(early, base + seconds(10)).has_value());
    CHECK(src.enqueue(late, base + seconds(20)).has_value());
    CHECK(!src.pull_due(base).has_value());
    auto claim = src.pull_due(base + seconds(10));
    CHECK(claim.has_value());
    CHECK(claim->task.id == 1);
    CHECK(src.pending() == 1);
  }

  // Checks that a claimed job is hidden until it is released.
  {
    InMemoryJobSource src;
    Task t = make_immediate("once", {});
    t.id = 3;
    CHECK(src.enqueue(t, base).has_value());
    auto first = src.pull_due(base);
    CHECK(first.has_value());
    CHECK(!src.pull_due(base).has_value());
    CHECK(src.release(*first, base));
    CHECK(src.pull_due(base).has_value());
  }

  // Checks that ack removes the job and rejects a stale claim token.
  {
    InMemoryJobSource src;
    Task t = make_immediate("done", {});
    t.id = 4;
    CHECK(src.enqueue(t, base).has_value());
    auto claim = src.pull_due(base);
    CHECK(claim.has_value());
    CHECK(src.ack(*claim));
    CHECK(!src.ack(*claim));
    CHECK(src.pending() == 0);
  }

  // Checks that release increments the attempt count of the retried job.
  {
    InMemoryJobSource src;
    Task t = make_immediate("retry", {});
    t.id = 5;
    CHECK(src.enqueue(t, base).has_value());
    auto first = src.pull_due(base);
    CHECK(first.has_value());
    CHECK(src.release(*first, base));
    CHECK(src.attempts_of(5) == 1);
    auto second = src.pull_due(base);
    CHECK(second.has_value());
    CHECK(second->attempts == 1);
    CHECK(src.ack(*second));
    CHECK(src.attempts_of(5) == -1);
  }

  // Checks that the puller acks successful jobs and respects the batch limit.
  {
    InMemoryJobSource src;
    ScriptedExecutor ex({true, true});
    JobPuller puller(src, ex);
    for (std::uint64_t id : {1u, 2u, 3u}) {
      Task t = make_immediate("job", {});
      t.id = id;
      CHECK(src.enqueue(t, base).has_value());
    }
    auto batch = puller.run_once(base, 2);
    CHECK(batch.pulled == 2);
    CHECK(batch.acked == 2);
    CHECK(src.pending() == 1);
    CHECK(puller.stats().pulled == 2);
  }

  // Checks that the puller releases failed executions so the job can be retried.
  {
    InMemoryJobSource src;
    ScriptedExecutor ex({false});
    JobPuller puller(src, ex);
    Task t = make_immediate("fail", {});
    t.id = 9;
    t.retries = 1;
    CHECK(src.enqueue(t, base).has_value());
    auto batch = puller.run_once(base, 1);
    CHECK(batch.failed == 1);
    CHECK(batch.released == 1);
    CHECK(src.attempts_of(9) == 1);
    CHECK(src.pending() == 1);
  }

  if (failures != 0) {
    std::cerr << failures << " check(s) failed\n";
    return 1;
  }
  std::cout << "all job puller checks passed\n";
  return 0;
}
