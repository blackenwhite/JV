#include "job_source.hpp"

#include <algorithm>

namespace sched {

void InMemoryJobSource::add(const Task& task, TimePoint due) {
  std::lock_guard<std::mutex> lock(mu_);
  rows_.push_back(Row{task, due, false, {}, 0});
}

std::optional<Claim> InMemoryJobSource::pull_due(TimePoint now) {
    std::lock_guard<std::mutex> lock(mu_);
    for(auto& row: rows_) {
        if(!row.claimed && row.due <= now) {
            row.claimed = true;
            row.token = "mem-" + std::to_string(next_token_++);
            return Claim{row.task, row.token, row.attempts};
        }
    }
    return std::nullopt;
}

bool InMemoryJobSource::ack(const Claim& claim) {
    std::lock_guard<std::mutex> lock(mu_);
    for(auto it = rows_.begin(); it!=rows_.end(); ++it) {
        if(it->task.id == claim.task.id && it->claimed && it->token == claim.token) {
            rows_.erase(it);
            return true;
        }
    }
    return false;
}

bool InMemoryJobSource::release(const Claim& claim) {
  std::lock_guard<std::mutex> lock(mu_);
  for (auto& row : rows_) {
    if (row.task.id == claim.task.id && row.claimed && row.token == claim.token) {
      row.claimed = false;
      row.token.clear();
      ++row.attempts;
      return true;
    }
  }
  return false;
}

std::size_t InMemoryJobSource::pending() const {
  std::lock_guard<std::mutex> lock(mu_);
  return static_cast<std::size_t>(std::count_if(
      rows_.begin(), rows_.end(), [](const Row& r) { return !r.claimed; }));
}

int InMemoryJobSource::attempts_of(std::uint64_t id) const {
  std::lock_guard<std::mutex> lock(mu_);
  for (const auto& row : rows_) {
    if (row.task.id == id) return row.attempts;
  }
  return -1;
}

}  // namespace sched