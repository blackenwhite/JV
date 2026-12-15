#pragma once

#include <cstddef>
#include <cstdint>
#include <mutex>
#include <optional>
#include <string>
#include <vector>

#include "task.hpp"

namespace sched {

struct Claim {
  Task task;
  std::string token;
  int attempts{0};
};

class JobSource {
 public:
  virtual ~JobSource() = default;

  virtual std::optional<std::uint64_t> enqueue(const Task& task,
                                               TimePoint due) = 0;

  // Returns the next due, unclaimed job and marks it claimed.
  virtual std::optional<Claim> pull_due(TimePoint now) = 0;

  // Completes a claimed job; false means the claim token is stale.
  virtual bool ack(const Claim& claim) = 0;

  // Puts a claimed job back, due again at retry_at.
  virtual bool release(const Claim& claim, TimePoint retry_at) = 0;

  // Moves a claimed job out of the retry loop permanently.
  virtual bool dead_letter(const Claim& claim) = 0;
};

class InMemoryJobSource : public JobSource {
 public:
  std::optional<std::uint64_t> enqueue(const Task& task, TimePoint due) override;

  std::optional<Claim> pull_due(TimePoint now) override;
  bool ack(const Claim& claim) override;
  bool release(const Claim& claim, TimePoint retry_at) override;
  bool dead_letter(const Claim& claim) override;

  std::size_t pending() const;
  std::size_t dead_count() const;
  int attempts_of(std::uint64_t id) const;

 private:
  enum class State { Pending, Claimed, Dead };

  struct Row {
    Task task;
    TimePoint due;
    State state{State::Pending};
    std::string token;
    int attempts{0};
  };

  mutable std::mutex mu_;
  std::vector<Row> rows_;
  std::uint64_t next_token_{1};
  std::uint64_t next_id_{1};
};

}  // namespace sched