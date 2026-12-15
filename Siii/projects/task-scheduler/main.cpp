#include <chrono>
#include <iostream>
#include <string>

#include "executor.hpp"
#include "job_puller.hpp"
#include "job_source.hpp"
#include "retry_policy.hpp"

namespace {

class FlakyExecutor : public sched::Executor {
 public:
  explicit FlakyExecutor(int fail_times) : left_(fail_times) {}

  sched::ExecResult execute(const sched::Task&) override {
    const bool ok = left_ <= 0;
    if (left_ > 0) --left_;
    return sched::ExecResult{ok, sched::Duration::zero(), ok ? "ok" : "boom"};
  }

 private:
  int left_{0};
};

void show(const sched::JobPuller::Stats& s) {
  std::cout << "pulled=" << s.pulled << " ok=" << s.succeeded
            << " failed=" << s.failed << " retried=" << s.released
            << " dead=" << s.dead_lettered << '\n';
}

}  // namespace

int main() {
  using namespace sched;
  using namespace std::chrono;
  const TimePoint base{};
  const RetryPolicy policy{milliseconds(1), milliseconds(5)};

  InMemoryJobSource retry_src;
  Task recover = make_immediate("recovers", {});
  recover.id = 1;
  recover.retries = 2;
  retry_src.add(recover, base);
  FlakyExecutor flaky(2);
  JobPuller retry_puller(retry_src, flaky, policy);

  std::cout << "recovering job:\n";
  show(retry_puller.run_once(base, 5));
  show(retry_puller.run_once(base + milliseconds(1), 5));
  show(retry_puller.run_once(base + milliseconds(3), 5));

  InMemoryJobSource dead_src;
  Task doomed = make_immediate("doomed", {});
  doomed.id = 2;
  doomed.retries = 1;
  dead_src.add(doomed, base);
  FlakyExecutor always_fails(100);
  JobPuller dead_puller(dead_src, always_fails, policy);

  std::cout << "doomed job:\n";
  show(dead_puller.run_once(base, 5));
  show(dead_puller.run_once(base + milliseconds(1), 5));
  show(dead_puller.run_once(base + milliseconds(10), 5));
}
