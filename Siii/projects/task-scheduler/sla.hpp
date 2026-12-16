#pragma once

#include <cstdint>
#include <vector>

#include "executor.hpp"

namespace sched {

struct SlaAlert {
  std::uint64_t task_id;
  Duration elapsed;
};

class SlaExecutor : public Executor {
 public:
  SlaExecutor(Executor& inner, Duration limit);

  ExecResult execute(const Task& task) override;

  const std::vector<SlaAlert>& alerts() const { return alerts_; }

 private:
  Executor& inner_;
  Duration limit_;
  std::vector<SlaAlert> alerts_;
};

}  // namespace sched
