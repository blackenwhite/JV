#pragma once

#include <chrono>

#include "task.hpp"

namespace sched {

struct RetryPolicy {
  Duration base = std::chrono::milliseconds{10};
  Duration cap = std::chrono::seconds{2};

  Duration delay_for(int attempts) const;
};

}  // namespace sched