#include "executor.hpp"

#include <thread>

namespace sched {

SimulatedExecutor::SimulatedExecutor(int min_ms, int max_ms, unsigned seed)
    : min_ms_(min_ms < 0 ? 0 : min_ms),
      max_ms_(max_ms < min_ms_ ? min_ms_ : max_ms),
      rng_(seed) {}

ExecResult SimulatedExecutor::execute(const Task& task) {
  std::uniform_int_distribution<int> dist(min_ms_, max_ms_);
  const int ms = dist(rng_);

  auto start = Clock::now();
  std::this_thread::sleep_for(std::chrono::milliseconds(ms));
  auto elapsed = Clock::now() - start;

  return ExecResult{true, duration_cast<Duration>(elapsed),
                    "simulated " + task.payload.name};
}

ExecResult RecordingExecutor::execute(const Task& task) {
  executed_.push_back(task);
  return ExecResult{true, Duration::zero(), "recorded " + task.payload.name};
}

}  // namespace sched
