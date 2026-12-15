#include <chrono>
#include <iostream>
#include <utility>
#include <vector>

#include "executor.hpp"
#include "job_puller.hpp"
#include "job_source.hpp"
#include "retry_policy.hpp"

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

  // Checks that backoff doubles per attempt and stops at the cap.
  {
    RetryPolicy p{milliseconds(10), milliseconds(40)};
    CHECK(p.delay_for(0) == milliseconds(10));
    CHECK(p.delay_for(1) == milliseconds(20));
    CHECK(p.delay_for(2) == milliseconds(40));
    CHECK(p.delay_for(9) == milliseconds(40));
  }

  // Checks that a released job is not due again until its backoff time arrives.
  {
    InMemoryJobSource src;
    Task t = make_immediate("later", {});
    t.id = 1;
    CHECK(src.enqueue(t, base).has_value());
    auto first = src.pull_due(base);
    CHECK(first.has_value());
    CHECK(src.release(*first, base + seconds(5)));
    CHECK(!src.pull_due(base + seconds(4)).has_value());
    CHECK(src.pull_due(base + seconds(5)).has_value());
  }

  // Checks that a job with a retry budget is retried with increasing delay and acked on success.
  {
    InMemoryJobSource src;
    ScriptedExecutor ex({false, false, true});
    JobPuller puller(src, ex, RetryPolicy{milliseconds(1), milliseconds(10)});
    Task t = make_immediate("recovers", {});
    t.id = 7;
    t.retries = 2;
    CHECK(src.enqueue(t, base).has_value());

    auto b1 = puller.run_once(base, 5);
    CHECK(b1.failed == 1);
    CHECK(b1.released == 1);
    CHECK(src.attempts_of(7) == 1);

    auto b2 = puller.run_once(base + milliseconds(1), 5);
    CHECK(b2.failed == 1);
    CHECK(b2.released == 1);
    CHECK(src.attempts_of(7) == 2);

    auto b3 = puller.run_once(base + milliseconds(3), 5);
    CHECK(b3.succeeded == 1);
    CHECK(b3.acked == 1);
    CHECK(src.pending() == 0);
    CHECK(src.attempts_of(7) == -1);
    CHECK(puller.stats().pulled == 3);
  }

  // Checks that a job whose budget is exhausted is dead-lettered and never pulled again.
  {
    InMemoryJobSource src;
    ScriptedExecutor ex({false});
    JobPuller puller(src, ex, RetryPolicy{milliseconds(1), milliseconds(5)});
    Task t = make_immediate("doomed", {});
    t.id = 8;
    t.retries = 1;
    CHECK(src.enqueue(t, base).has_value());

    auto b1 = puller.run_once(base, 5);
    CHECK(b1.failed == 1);
    CHECK(b1.released == 1);

    auto b2 = puller.run_once(base + milliseconds(1), 5);
    CHECK(b2.failed == 1);
    CHECK(b2.dead_lettered == 1);
    CHECK(b2.released == 0);
    CHECK(src.dead_count() == 1);
    CHECK(src.pending() == 0);
    CHECK(src.attempts_of(8) == 2);
    CHECK(!src.pull_due(base + seconds(1)).has_value());
  }

  // Checks that a stale claim token cannot ack, release, or dead-letter a job.
  {
    InMemoryJobSource src;
    Task t = make_immediate("stale", {});
    t.id = 10;
    CHECK(src.enqueue(t, base).has_value());
    auto first = src.pull_due(base);
    CHECK(first.has_value());
    Claim stale = *first;
    CHECK(src.release(*first, base));
    CHECK(!src.ack(stale));
    CHECK(!src.release(stale, base));
    CHECK(!src.dead_letter(stale));
  }

  if (failures != 0) {
    std::cerr << failures << " check(s) failed\n";
    return 1;
  }
  std::cout << "all fault tolerance checks passed\n";
  return 0;
}
