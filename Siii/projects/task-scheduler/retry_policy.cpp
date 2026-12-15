#include "retry_policy.hpp"

namespace sched {

Duration RetryPolicy::delay_for(int attempts) const {
  const Duration floor = base < Duration::zero() ? Duration::zero() : base;
  const Duration ceiling = cap < floor ? floor : cap;

  Duration delay = floor;
  for (int i = 0; i < attempts && delay <= ceiling / 2; ++i) {
    delay *= 2;
  }
  return delay > ceiling ? ceiling : delay;
}

}  // namespace sched