#pragma once

#include <cstddef>
#include <functional>
#include <optional>
#include <queue>

#include "task.hpp"

namespace sched {

class Scheduler {
 public:
  using Handler = std::function<void(const Task&)>;

  // adds an immediate, fixed-time, or cron task; rejects invalid tasks
  bool add(Task t, TimePoint now);

  // delivers every task due at or before `now`, then removes it from the queue
  std::size_t run_due(TimePoint now, const Handler& handler);

  std::size_t pending() const { return q_.size(); }

 private:
  struct Entry {
    TimePoint due;
    Task task;
    bool recurring{false};

    // inverted so priority_queue exposes the earliest due time on top
    bool operator<(const Entry& other) const { return due > other.due; }
  };

  std::priority_queue<Entry> q_;
};

// due time: `now` for immediate, run_at for fixed, next cron time otherwise
std::optional<TimePoint> due_of(const Task& t, TimePoint now);

}  // namespace sched