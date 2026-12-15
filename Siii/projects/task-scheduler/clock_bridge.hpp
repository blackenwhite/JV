#pragma once

#include <chrono>
#include <cstdint>

#include "task.hpp"

namespace sched {

std::chrono::system_clock::time_point wall_of(TimePoint now);

TimePoint steady_of(std::chrono::system_clock::time_point wall,
                    TimePoint steady_now);

std::int64_t to_us(std::chrono::system_clock::time_point wall);

std::chrono::system_clock::time_point from_us(std::int64_t us);

}  // namespace sched