#include "economics.hpp"

#include <algorithm>
#include <chrono>
#include <numeric>

namespace sched {
namespace {

Duration percentile(const std::vector<Duration>& sorted, int pct) {
  if (sorted.empty()) return Duration::zero();
  const std::size_t n = sorted.size();
  const std::size_t idx = static_cast<std::size_t>(pct) * (n - 1) / 100;
  return sorted[idx];
}

}  // namespace

Economics summarize(const std::vector<UnitCost>& costs, Duration wall) {
  std::vector<Duration> works;
  works.reserve(costs.size());
  for (const auto& c : costs) {
    if (c.ok) works.push_back(c.work);
  }

  Economics out;
  out.units = works.size();
  out.wall = wall;
  if (out.units == 0) return out;

  const Duration sum =
      std::accumulate(works.begin(), works.end(), Duration::zero());
  out.mean = sum / static_cast<Duration::rep>(out.units);

  std::sort(works.begin(), works.end());
  out.p50 = percentile(works, 50);
  out.p99 = percentile(works, 99);

  const double seconds = std::chrono::duration<double>(wall).count();
  if (seconds > 0) {
    out.units_per_second = static_cast<double>(out.units) / seconds;
  }
  return out;
}

MeteredExecutor::MeteredExecutor(Executor& inner) : inner_(inner) {}

ExecResult MeteredExecutor::execute(const Task& task) {
  ExecResult r = inner_.execute(task);
  if (r.ok) costs_.push_back(UnitCost{true, r.elapsed});
  return r;
}

}  // namespace sched
