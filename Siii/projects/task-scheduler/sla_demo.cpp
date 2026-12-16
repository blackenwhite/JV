#include <chrono>
#include <cstdlib>
#include <iostream>

#include "executor.hpp"
#include "intake.hpp"
#include "job_puller.hpp"
#include "postgres_job_source.hpp"
#include "sla.hpp"

namespace {

class InducedFailureExecutor : public sched::Executor {
 public:
  sched::ExecResult execute(const sched::Task& task) override {
    sched::ExecResult result = simulated_.execute(task);

    if (task.payload.name == "sla-fail") {
      result.ok = false;
      result.detail = "induced failure";
    }

    return result;
  }

 private:
  sched::SimulatedExecutor simulated_{2, 2};
};

}  // namespace

int main() {
  using namespace sched;
  using namespace std::chrono;

  const char* dsn = std::getenv("SCHED_PG_DSN");
  if (!dsn || !*dsn) {
    std::cerr << "set SCHED_PG_DSN\n";
    return 1;
  }

  if (!PostgresJobSource::setup_schema(dsn)) {
    std::cerr << "schema setup failed\n";
    return 1;
  }

  PostgresJobSource source(dsn);
  if (!source.healthy()) {
    std::cerr << "postgres not healthy\n";
    return 1;
  }

  Intake intake(source);

  Task failed = make_immediate("sla-fail", {});
  failed.retries = 0;
  auto failed_id = intake.submit(failed);
  if (!failed_id) {
    std::cerr << "failed to submit sla-fail\n";
    return 1;
  }

  Task successful = make_immediate("sla-ok", {});
  successful.retries = 0;
  auto successful_id = intake.submit(successful);
  if (!successful_id) {
    std::cerr << "failed to submit sla-ok\n";
    return 1;
  }

  std::cout << "submitted sla-fail id=" << *failed_id
            << " sla-ok id=" << *successful_id << '\n';

  InducedFailureExecutor simulated;
  SlaExecutor monitored(simulated, milliseconds(1));
  JobPuller puller(source, monitored);

  auto batch = puller.run_once(Clock::now(), 2);

  for (const SlaAlert& alert : monitored.alerts()) {
    std::cout << "SLA alert id=" << alert.task_id
              << " elapsed_us="
              << duration_cast<microseconds>(alert.elapsed).count()
              << " limit_us=1000\n";
  }

  std::cout << "pulled=" << batch.pulled
            << " succeeded=" << batch.succeeded
            << " failed=" << batch.failed
            << " acked=" << batch.acked
            << " dead_lettered=" << batch.dead_lettered << '\n';

  bool saw_failed = false;
  bool saw_successful = false;
  for (const SlaAlert& alert : monitored.alerts()) {
    if (alert.task_id == *failed_id) saw_failed = true;
    if (alert.task_id == *successful_id) saw_successful = true;
  }

  if (batch.pulled != 2 || batch.succeeded != 1 || batch.failed != 1 ||
      batch.acked != 1 || batch.dead_lettered != 1 ||
      monitored.alerts().size() != 2 || !saw_failed || !saw_successful) {
    std::cerr << "unexpected results; other due jobs may already be pending\n";
    return 1;
  }

  return 0;
}
