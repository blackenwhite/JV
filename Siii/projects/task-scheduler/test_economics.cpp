#include <chrono>
#include <iostream>
#include <vector>

#include "economics.hpp"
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

class ScriptedDurationExecutor : public sched::Executor {
 public:
  explicit ScriptedDurationExecutor(std::vector<sched::ExecResult> results)
      : results_(std::move(results)) {}

  sched::ExecResult execute(const sched::Task&) override {
    if (index_ >= results_.size()) {
      return sched::ExecResult{true, sched::Duration::zero(), "empty"};
    }
    return results_[index_++];
  }

 private:
  std::vector<sched::ExecResult> results_;
  std::size_t index_{0};
};
}  // namespace

int main() {
  using namespace sched;
  using namespace std::chrono;

  // Checks that summarize uses only successful samples and the known percentile index.
  {
    const std::vector<UnitCost> costs{
        {true, milliseconds(10)},
        {false, milliseconds(999)},
        {true, milliseconds(20)},
        {true, milliseconds(30)},
        {true, milliseconds(40)},
        {true, milliseconds(50)},
    };
    Economics e = summarize(costs, milliseconds(200));
    CHECK(e.units == 5);
    CHECK(e.wall == milliseconds(200));
    CHECK(e.mean == milliseconds(30));
    CHECK(e.p50 == milliseconds(30));
    CHECK(e.p99 == milliseconds(40));
    CHECK(e.units_per_second == 25.0);
  }

  // Checks that summarize of no successful units returns zeros and does not divide by a zero wall.
  {
    Economics e = summarize({{false, milliseconds(5)}}, Duration::zero());
    CHECK(e.units == 0);
    CHECK(e.mean == Duration::zero());
    CHECK(e.p50 == Duration::zero());
    CHECK(e.p99 == Duration::zero());
    CHECK(e.units_per_second == 0.0);
  }

  // Checks that MeteredExecutor records inner elapsed only for successful executes.
  {
    ScriptedDurationExecutor inner({
        ExecResult{true, milliseconds(10), "ok"},
        ExecResult{false, milliseconds(80), "fail"},
        ExecResult{true, milliseconds(20), "ok"},
    });
    MeteredExecutor metered(inner);
    CHECK(metered.execute(make_immediate("a", {})).ok);
    CHECK(!metered.execute(make_immediate("b", {})).ok);
    CHECK(metered.execute(make_immediate("c", {})).ok);
    CHECK(metered.completed_costs().size() == 2);
    CHECK(metered.completed_costs()[0].work == milliseconds(10));
    CHECK(metered.completed_costs()[1].work == milliseconds(20));
  }

  if (failures != 0) {
    std::cerr << failures << " check(s) failed\n";
    return 1;
  }
  std::cout << "all economics checks passed\n";
  return 0;
}
