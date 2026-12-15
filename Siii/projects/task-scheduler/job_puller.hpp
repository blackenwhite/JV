#pragma once

#include <cstddef>

#include "executor.hpp"
#include "job_source.hpp"
#include "retry_policy.hpp"

namespace sched {

class JobPuller {
 public:
  JobPuller(JobSource& source, Executor& executor,
            RetryPolicy policy = RetryPolicy{});

  struct Stats {
    std::size_t pulled{0};
    std::size_t succeeded{0};
    std::size_t failed{0};
    std::size_t acked{0};
    std::size_t released{0};
    std::size_t dead_lettered{0};
  };

  Stats run_once(TimePoint now, std::size_t limit);
  const Stats& stats() const { return stats_; }

 private:
  JobSource& source_;
  Executor& executor_;
  RetryPolicy policy_;
  Stats stats_;
};

}  // namespace sched