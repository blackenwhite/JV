#pragma once

#include <chrono>
#include <cstddef>
#include <cstdint>
#include <optional>
#include <string>
#include <vector>

namespace sched {

using Clock = std::chrono::steady_clock;
using TimePoint = Clock::time_point;
using Duration = Clock::duration;

enum class TaskKind { Immediate, FixedTime, Cron };

struct CronSpec {
  std::string
      expression;  // five fields: minute hour day-of-month month day-of-week
};

struct TaskPayload {
  std::string name;
  std::vector<std::byte> data;
};

struct Task {
  std::uint64_t id{0};
  TaskKind kind{TaskKind::Immediate};
  TaskPayload payload;
  std::optional<TimePoint> run_at;  // set only for FixedTime
  std::optional<CronSpec> cron;     // set only for Cron
  int retries{0};                   // retry budget used by later steps
};

std::string to_string(TaskKind kind);

Task make_immediate(std::string name, std::vector<std::byte> data);
Task make_fixed(std::string name, std::vector<std::byte> data, TimePoint at);
Task make_cron(std::string name, std::vector<std::byte> data,
               std::string expression);

bool valid(const Task& t);
std::string describe(const Task& t);

}  // namespace sched