#pragma once

#include <array>
#include <chrono>
#include <optional>
#include <string>

#include "task.hpp"

namespace sched {
struct CronFields {
  std::array<std::array<bool, 60>, 5> match{};
  bool dom_any{false};
  bool dow_any{false};
};

bool parse_cron(const std::string& expression, CronFields& out);

std::optional<std::chrono::system_clock::time_point> next_cron_after(
    const CronFields& f, std::chrono::system_clock::time_point after);

std::optional<Duration> cron_delay(const std::string& expression,
                                   TimePoint now);
}  // namespace sched