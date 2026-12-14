#include "scheduler.hpp"

#include <utility>

namespace sched {

std::optional<TimePoint> due_of(const Task& t, TimePoint now) {
    switch (t.kind) {
        case TaskKind::Immediate: return now;
        case TaskKind::FixedTime: return t.run_at;
        case TaskKind::Cron:      return std::nullopt; // Step 3 computes cron due times
    }
    return std::nullopt;
}

bool Scheduler::add(Task t, TimePoint now) {
    if (!valid(t)) return false;
    if (t.kind == TaskKind::Cron) return false;
    auto due = due_of(t, now);
    if (!due) return false;
    q_.push(Entry{*due, std::move(t)});
    return true;
}

std::size_t Scheduler::run_due(TimePoint now, const Handler& handler) {
    std::size_t ran = 0;
    while (!q_.empty() && q_.top().due <= now) {
        Task t = q_.top().task;   // top() is const, so copy here
        q_.pop();
        handler(t);
        ++ran;
    }
    return ran;
}

} // namespace sched