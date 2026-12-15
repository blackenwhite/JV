#include "job_puller.hpp"

namespace sched {

JobPuller::JobPuller(JobSource& source, Executor& executor)
    : source_(source), executor_(executor) {}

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
      if (source_.release(*claim)) ++batch.released;
    }
  }

  stats_.pulled += batch.pulled;
  stats_.succeeded += batch.succeeded;
  stats_.failed += batch.failed;
  stats_.acked += batch.acked;
  stats_.released += batch.released;
  return batch;
}

}  // namespace sched