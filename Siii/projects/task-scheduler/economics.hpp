#pragma once

#include <cstddef>
#include <vector>

#include "executor.hpp"

namespace sched {

struct UnitCost {
  bool ok{true};
  Duration work{};
};

struct Economics {
  std::size_t units{0};
  Duration wall{};
  Duration mean{};
  Duration p50{};
  Duration p99{};
  double units_per_second{0};
};

Economics summarize(const std::vector<UnitCost>& costs, Duration wall);

class MeteredExecutor : public Executor {
 public:
  explicit MeteredExecutor(Executor& inner);

  ExecResult execute(const Task& task) override;

  const std::vector<UnitCost>& completed_costs() const { return costs_; }

 private:
  Executor& inner_;
  std::vector<UnitCost> costs_;
};

}  // namespace sched
