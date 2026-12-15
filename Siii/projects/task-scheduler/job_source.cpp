#include "job_source.hpp"

#include <algorithm>

namespace sched {

std::optional<std::uint64_t> InMemoryJobSource::enqueue(const Task& task,
                                                        TimePoint due) {
  std::lock_guard<std::mutex> lock(mu_);
  Task stored = task;
  if (stored.id == 0) stored.id = next_id_++;
  rows_.push_back(Row{stored, due, State::Pending, {}, 0});
  return stored.id;
}

std::optional<Claim> InMemoryJobSource::pull_due(TimePoint now) {
  std::lock_guard<std::mutex> lock(mu_);
  for (auto& row : rows_) {
    if (row.state == State::Pending && row.due <= now) {
      row.state = State::Claimed;
      row.token = "mem-" + std::to_string(next_token_++);
      return Claim{row.task, row.token, row.attempts};
    }
  }
  return std::nullopt;
}

bool InMemoryJobSource::ack(const Claim& claim) {
  std::lock_guard<std::mutex> lock(mu_);
  for (auto it = rows_.begin(); it != rows_.end(); ++it) {
    if (it->task.id == claim.task.id && it->state == State::Claimed &&
        it->token == claim.token) {
      rows_.erase(it);
      return true;
    }
  }
  return false;
}

bool InMemoryJobSource::release(const Claim& claim, TimePoint retry_at) {
  std::lock_guard<std::mutex> lock(mu_);
  for (auto& row : rows_) {
    if (row.task.id == claim.task.id && row.state == State::Claimed &&
        row.token == claim.token) {
      row.state = State::Pending;
      row.due = retry_at;
      row.token.clear();
      ++row.attempts;
      return true;
    }
  }
  return false;
}

bool InMemoryJobSource::dead_letter(const Claim& claim) {
  std::lock_guard<std::mutex> lock(mu_);
  for (auto& row : rows_) {
    if (row.task.id == claim.task.id && row.state == State::Claimed &&
        row.token == claim.token) {
      row.state = State::Dead;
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
      rows_.begin(), rows_.end(),
      [](const Row& r) { return r.state == State::Pending; }));
}

std::size_t InMemoryJobSource::dead_count() const {
  std::lock_guard<std::mutex> lock(mu_);
  return static_cast<std::size_t>(std::count_if(
      rows_.begin(), rows_.end(),
      [](const Row& r) { return r.state == State::Dead; }));
}

int InMemoryJobSource::attempts_of(std::uint64_t id) const {
  std::lock_guard<std::mutex> lock(mu_);
  for (const auto& row : rows_) {
    if (row.task.id == id) return row.attempts;
  }
  return -1;
}

}  // namespace sched