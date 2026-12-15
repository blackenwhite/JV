#include "intake.hpp"

#include "scheduler.hpp"

namespace sched {

Intake::Intake(JobSource& source) : source_(source) {}

std::optional<std::uint64_t> Intake::submit(Task t) {
  if (!valid(t)) return std::nullopt;
  auto due = due_of(t, Clock::now());
  if (!due) return std::nullopt;
  return source_.enqueue(t, *due);
}

}  // namespace sched
