#include "sla.hpp"

namespace sched {

SlaExecutor::SlaExecutor(Executor& inner, Duration limit)
    : inner_(inner), limit_(limit) {}

ExecResult SlaExecutor::execute(const Task& task) {
  ExecResult result = inner_.execute(task);

  if (result.elapsed > limit_) {
    alerts_.push_back(SlaAlert{task.id, result.elapsed});
  }

  return result;
}

}  // namespace sched
