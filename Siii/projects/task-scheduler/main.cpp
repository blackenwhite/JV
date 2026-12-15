#include <chrono>
#include <cstdlib>
#include <iostream>
#include <string>

#include "economics.hpp"
#include "executor.hpp"
#include "intake.hpp"
#include "job_puller.hpp"
#include "job_source.hpp"
#include "retry_policy.hpp"

#ifdef SCHED_HAS_POSTGRES
#include "postgres_job_source.hpp"
#endif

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

void show_submit(sched::JobSource& source, const char* label) {
  using namespace sched;
  Intake intake(source);
  Task t = make_immediate(std::string(label) + "-job", {std::byte{7}});
  t.retries = 1;
  auto id = intake.submit(t);
  if (!id) {
    std::cout << label << " submit rejected\n";
    return;
  }
  auto claim = source.pull_due(Clock::now());
  if (!claim) {
    std::cout << label << " submit id=" << *id << " but pull found nothing\n";
    return;
  }
  std::cout << label << " submit id=" << *id << " pull id=" << claim->task.id
            << " name=" << claim->task.payload.name << '\n';
  source.ack(*claim);
}

void run_in_memory_demo() {
  using namespace sched;
  using namespace std::chrono;
  const TimePoint base{};
  const RetryPolicy policy{milliseconds(1), milliseconds(5)};

  InMemoryJobSource retry_src;
  Task recover = make_immediate("recovers", {});
  recover.id = 1;
  recover.retries = 2;
  retry_src.enqueue(recover, base);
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
  dead_src.enqueue(doomed, base);
  FlakyExecutor always_fails(100);
  JobPuller dead_puller(dead_src, always_fails, policy);

  std::cout << "doomed job:\n";
  show(dead_puller.run_once(base, 5));
  show(dead_puller.run_once(base + milliseconds(1), 5));
  show(dead_puller.run_once(base + milliseconds(10), 5));

  InMemoryJobSource mem;
  std::cout << "submit then pull:\n";
  show_submit(mem, "memory");
}

#ifdef SCHED_HAS_POSTGRES
int submit_pending(const char* dsn) {
  using namespace sched;
  if (!PostgresJobSource::setup_schema(dsn)) {
    std::cout << "schema setup failed\n";
    return 1;
  }
  PostgresJobSource pg(dsn);
  if (!pg.healthy()) {
    std::cout << "postgres not healthy\n";
    return 1;
  }
  Intake intake(pg);
  Task t = make_immediate("restart-job", {std::byte{10}});
  t.retries = 4;
  auto id = intake.submit(t);
  if (!id) {
    std::cout << "submit-pending rejected\n";
    return 1;
  }
  std::cout << "submit-pending id=" << *id
            << " name=restart-job payload=0x0a retries=4 (not claimed)\n";
  return 0;
}

int pull_pending(const char* dsn) {
  using namespace sched;
  PostgresJobSource pg(dsn);
  if (!pg.healthy()) {
    std::cout << "postgres not healthy\n";
    return 1;
  }
  auto claim = pg.pull_due(Clock::now());
  if (!claim) {
    std::cout << "pull-pending found nothing\n";
    return 1;
  }
  std::cout << "pull-pending id=" << claim->task.id
            << " name=" << claim->task.payload.name
            << " payload_size=" << claim->task.payload.data.size();
  if (!claim->task.payload.data.empty()) {
    std::cout << " payload0="
              << static_cast<unsigned>(claim->task.payload.data[0]);
  }
  std::cout << " retries=" << claim->task.retries << '\n';
  return 0;
}

void print_economics(const sched::Economics& e) {
  using namespace std::chrono;
  std::cout << "economics units=" << e.units
            << " wall_us=" << duration_cast<microseconds>(e.wall).count()
            << " mean_us=" << duration_cast<microseconds>(e.mean).count()
            << " p50_us=" << duration_cast<microseconds>(e.p50).count()
            << " p99_us=" << duration_cast<microseconds>(e.p99).count()
            << " units_per_second=" << e.units_per_second << '\n';
}

int run_economics(const char* dsn) {
  using namespace sched;
  using namespace std::chrono;
  if (!PostgresJobSource::setup_schema(dsn)) {
    std::cout << "schema setup failed\n";
    return 1;
  }
  PostgresJobSource pg(dsn);
  if (!pg.healthy()) {
    std::cout << "postgres not healthy\n";
    return 1;
  }
  if (!pg.clear()) {
    std::cout << "clear failed\n";
    return 1;
  }
  Intake intake(pg);
  for (int i = 0; i < 5; ++i) {
    Task t = make_immediate("econ-job", {std::byte{11}});
    auto id = intake.submit(t);
    if (!id) {
      std::cout << "economics submit rejected\n";
      return 1;
    }
    std::cout << "economics submit id=" << *id << " name=econ-job\n";
  }
  SimulatedExecutor sim(2, 2);
  MeteredExecutor metered(sim);
  JobPuller puller(pg, metered);
  const auto wall_start = Clock::now();
  auto batch = puller.run_once(Clock::now(), 5);
  const auto wall = Clock::now() - wall_start;
  std::cout << "pulled=" << batch.pulled << " ok=" << batch.succeeded
            << " failed=" << batch.failed << '\n';
  print_economics(summarize(metered.completed_costs(), wall));
  return batch.succeeded == 5 ? 0 : 1;
}
#endif

}  // namespace

int main(int argc, char** argv) {
  const std::string cmd = argc > 1 ? argv[1] : "";
  if (cmd == "submit-pending" || cmd == "pull-pending" || cmd == "economics") {
#ifdef SCHED_HAS_POSTGRES
    const char* dsn = std::getenv("SCHED_PG_DSN");
    if (!dsn) {
      std::cout << "set SCHED_PG_DSN\n";
      return 1;
    }
    if (cmd == "submit-pending") return submit_pending(dsn);
    if (cmd == "pull-pending") return pull_pending(dsn);
    return run_economics(dsn);
#else
    std::cout << "rebuild with -DSCHED_WITH_POSTGRES=ON\n";
    return 1;
#endif
  }
  run_in_memory_demo();
  return 0;
}
