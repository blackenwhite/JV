#include "clock_bridge.hpp"

namespace sched {
using namespace std::chrono;

system_clock::time_point wall_of(TimePoint now) {
  auto offset = duration_cast<system_clock::duration>(now - Clock::now());
  return system_clock::now() + offset;
}

TimePoint steady_of(system_clock::time_point wall, TimePoint steady_now) {
  auto offset = duration_cast<Clock::duration>(wall - system_clock::now());
  return steady_now + offset;
}

std::int64_t to_us(system_clock::time_point wall) {
  return duration_cast<microseconds>(wall.time_since_epoch()).count();
}

system_clock::time_point from_us(std::int64_t us) {
  return system_clock::time_point{microseconds{us}};
}

}  // namespace sched