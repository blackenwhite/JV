#include "scheduler.hpp"

#include <utility>

#include "cron.hpp"

namespace sched {

std::optional<TimePoint> due_of(const Task& t, TimePoint now) {
  switch (t.kind) {
    case TaskKind::Immediate:
      return now;
    case TaskKind::FixedTime:
      return t.run_at;
    case TaskKind::Cron: {
      if (!t.cron) return std::nullopt;
      if (auto delay = cron_delay(t.cron->expression, now)) return now + *delay;
      return std::nullopt;
    }
  }
  return std::nullopt;
}

bool Scheduler::add(Task t, TimePoint now) {
  if (!valid(t)) return false;
  auto due = due_of(t, now);
  if (!due) return false;
  const bool recurring = (t.kind == TaskKind::Cron);
  q_.push(Entry{*due, std::move(t), recurring});
  return true;
}

std::size_t Scheduler::run_due(TimePoint now, const Handler& handler) {
  std::size_t ran = 0;
  while (!q_.empty() && q_.top().due <= now) {
    Entry e = q_.top();  // top() is const, so copy here
    q_.pop();
    handler(e.task);
    ++ran;
    if (e.recurring) {
      auto next = due_of(e.task, now);
      if (next && *next > now) {
        e.due = *next;
        q_.push(std::move(e));
      }
    }
  }
  return ran;
}

}  // namespace sched