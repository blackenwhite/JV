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

  // Returns the next due, unclaimed job and marks it claimed.
  virtual std::optional<Claim> pull_due(TimePoint now) = 0;

  // Completes a claimed job; false means the claim token is stale.
  virtual bool ack(const Claim& claim) = 0;

  // Puts a claimed job back so it can be retried.
  virtual bool release(const Claim& claim) = 0;
};

class InMemoryJobSource : public JobSource {
 public:
  void add(const Task& task, TimePoint due);

  std::optional<Claim> pull_due(TimePoint now) override;
  bool ack(const Claim& claim) override;
  bool release(const Claim& claim) override;

  std::size_t pending() const;
  int attempts_of(std::uint64_t id) const;

 private:
  struct Row {
    Task task;
    TimePoint due;
    bool claimed{false};
    std::string token;
    int attempts{0};
  };

  mutable std::mutex mu_;
  std::vector<Row> rows_;
  std::uint64_t next_token_{1};
};

}  // namespace sched