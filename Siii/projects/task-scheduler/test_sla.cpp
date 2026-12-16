#include <chrono>
#include <iostream>

#include "sla.hpp"
#include "task.hpp"

namespace {

int failures = 0;

#define CHECK(expr)                                                \
  do {                                                             \
    if (!(expr)) {                                                 \
      std::cerr << "FAIL line " << __LINE__ << ": " #expr << '\n'; \
      ++failures;                                                  \
    }                                                              \
  } while (false)

class FixedExecutor : public sched::Executor {
 public:
  explicit FixedExecutor(sched::ExecResult result) : result_(result) {}

  sched::ExecResult execute(const sched::Task&) override {
    return result_;
  }

 private:
  sched::ExecResult result_;
};

}  // namespace

int main() {
  using namespace sched;
  using namespace std::chrono;

  // Checks that an execution at the SLA limit does not raise an alert.
  {
    FixedExecutor inner(ExecResult{true, milliseconds(5), "ok"});
    SlaExecutor monitored(inner, milliseconds(5));

    Task task = make_immediate("on-time", {});
    task.id = 1;

    ExecResult result = monitored.execute(task);

    CHECK(result.ok);
    CHECK(result.elapsed == milliseconds(5));
    CHECK(monitored.alerts().empty());
  }

  // Checks that a slow execution raises an alert with its job id and duration.
  {
    FixedExecutor inner(ExecResult{true, milliseconds(6), "ok"});
    SlaExecutor monitored(inner, milliseconds(5));

    Task task = make_immediate("slow", {});
    task.id = 2;

    ExecResult result = monitored.execute(task);

    CHECK(result.ok);
    CHECK(monitored.alerts().size() == 1);
    if (monitored.alerts().size() == 1) {
      CHECK(monitored.alerts()[0].task_id == 2);
      CHECK(monitored.alerts()[0].elapsed == milliseconds(6));
    }
  }

  // Checks that a slow failed execution raises an alert and preserves the failure.
  {
    FixedExecutor inner(ExecResult{false, milliseconds(8), "induced failure"});
    SlaExecutor monitored(inner, milliseconds(5));

    Task task = make_immediate("failed", {});
    task.id = 3;

    ExecResult result = monitored.execute(task);

    CHECK(!result.ok);
    CHECK(result.detail == "induced failure");
    CHECK(monitored.alerts().size() == 1);
    if (monitored.alerts().size() == 1) {
      CHECK(monitored.alerts()[0].task_id == 3);
    }
  }

  if (failures != 0) {
    std::cerr << failures << " check(s) failed\n";
    return 1;
  }

  std::cout << "all SLA checks passed\n";
  return 0;
}
