#pragma once

#include <chrono>
#include <random>
#include <string>
#include <vector>

#include "task.hpp"

namespace sched {

struct ExecResult {
  bool ok{true};
  Duration elapsed{};
  std::string detail;
};

class Executor {
 public:
  virtual ~Executor() = default;
  virtual ExecResult execute(const Task& task) = 0;
};

class SimulatedExecutor : public Executor {
 public:
  explicit SimulatedExecutor(int min_ms = 1, int max_ms = 5, unsigned seed = 42);

  ExecResult execute(const Task& task) override;

 private:
  int min_ms_;
  int max_ms_;
  std::mt19937 rng_;
};

class RecordingExecutor : public Executor {
 public:
  ExecResult execute(const Task& task) override;

  const std::vector<Task>& executed() const { return executed_; }
  void clear() { executed_.clear(); }

 private:
  std::vector<Task> executed_;
};

}  // namespace sched
