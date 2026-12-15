#include <chrono>
#include <iostream>
#include <optional>

#include "cron.hpp"

namespace {
int failures = 0;

#define CHECK(expr)                                                \
  do {                                                             \
    if (!(expr)) {                                                 \
      std::cerr << "FAIL line " << __LINE__ << ": " #expr << '\n'; \
      ++failures;                                                  \
    }                                                              \
  } while (false)
}  // namespace

int main() {
  using namespace std::chrono;
  using sched::CronFields;

  // Checks that a wildcard expression yields the next whole minute after the given time.
  {
    CronFields f;
    CHECK(sched::parse_cron("* * * * *", f));
    auto after = sys_days{2026y / December / 15} + hours{10} + minutes{30};
    auto next = sched::next_cron_after(f, after);
    CHECK(next.has_value());
    CHECK(*next == after + minutes{1});
  }

  // Checks that a step expression fires on multiples of the step within the hour.
  {
    CronFields f;
    CHECK(sched::parse_cron("*/15 * * * *", f));
    auto after = sys_days{2026y / December / 15} + hours{10} + minutes{30};
    auto next = sched::next_cron_after(f, after);
    CHECK(next.has_value());
    CHECK(*next == after + minutes{15});
  }

  // Checks that a weekday restriction finds the next matching Monday at 09:00.
  {
    CronFields f;
    CHECK(sched::parse_cron("0 9 * * 1", f));
    auto after = sys_days{2026y / December / 14} + hours{10};
    auto next = sched::next_cron_after(f, after);
    CHECK(next.has_value());
    CHECK(*next == sys_days{2026y / December / 21} + hours{9});
  }

  // Checks that a day-of-month restriction skips to the first day of the next month.
  {
    CronFields f;
    CHECK(sched::parse_cron("0 0 1 * *", f));
    auto after = sys_days{2026y / December / 15} + hours{12};
    auto next = sched::next_cron_after(f, after);
    CHECK(next.has_value());
    CHECK(*next == sys_days{2027y / January / 1});
  }

  // Checks that out-of-range values, a zero step, and the wrong field count are rejected.
  {
    CronFields f;
    CHECK(!sched::parse_cron("61 * * * *", f));
    CHECK(!sched::parse_cron("*/0 * * * *", f));
    CHECK(!sched::parse_cron("* * *", f));
  }

  // Checks that a combined range-with-step field marks only the stepped values.
  {
    CronFields f;
    CHECK(sched::parse_cron("5-10/2 * * * *", f));
    CHECK(f.match[0][5]);
    CHECK(!f.match[0][6]);
    CHECK(f.match[0][7]);
    CHECK(f.match[0][9]);
    CHECK(!f.match[0][11]);
  }

  if (failures != 0) {
    std::cerr << failures << " check(s) failed\n";
    return 1;
  }
  std::cout << "all cron checks passed\n";
  return 0;
}