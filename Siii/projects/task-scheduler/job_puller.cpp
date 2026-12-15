#include "job_puller.hpp"

namespace sched {

JobPuller::JobPuller(JobSource& source, Executor& executor, RetryPolicy policy)
    : source_(source), executor_(executor), policy_(policy) {}

JobPuller::Stats JobPuller::run_once(TimePoint now, std::size_t limit) {
  Stats batch;
  for (std::size_t i = 0; i < limit; ++i) {
    auto claim = source_.pull_due(now);
    if (!claim) break;

    ++batch.pulled;
    ExecResult result = executor_.execute(claim->task);
    if (result.ok) {
      ++batch.succeeded;
      if (source_.ack(*claim)) ++batch.acked;
    } else {
      ++batch.failed;
      if (claim->attempts < claim->task.retries) {
        TimePoint retry_at = now + policy_.delay_for(claim->attempts);
        if (source_.release(*claim, retry_at)) ++batch.released;
      } else {
        if (source_.dead_letter(*claim)) ++batch.dead_lettered;
      }
    }
  }

  stats_.pulled += batch.pulled;
  stats_.succeeded += batch.succeeded;
  stats_.failed += batch.failed;
  stats_.acked += batch.acked;
  stats_.released += batch.released;
  stats_.dead_lettered += batch.dead_lettered;
  return batch;
}

}  // namespace sched