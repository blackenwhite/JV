#include "cron.hpp"

#include <charconv>
#include <sstream>
#include <string>

namespace sched {
namespace {

bool parse_int(const std::string& s, int& out) {
  if (s.empty()) return false;
  int value = 0;
  auto [ptr, ec] = std::from_chars(s.data(), s.data() + s.size(), value);
  if (ec != std::errc{} || ptr != s.data() + s.size()) return false;
  out = value;
  return true;
}

bool apply_part(const std::string& part, int lo, int hi, std::array<bool, 60>& bits) {
  std::string range = part;
  int step = 1;
  auto slash = part.find('/');
  if (slash != std::string::npos) {
    range = part.substr(0, slash);
    if (!parse_int(part.substr(slash + 1), step) || step <= 0) return false;
  }

  int a = 0;
  int b = 0;
  if (range == "*") {
    a = lo;
    b = hi;
  } else {
    auto dash = range.find('-');
    if (dash == std::string::npos) {
      if (!parse_int(range, a)) return false;
      b = a;
    } else {
      if (!parse_int(range.substr(0, dash), a)) return false;
      if (!parse_int(range.substr(dash + 1), b)) return false;
      if (a > b) return false;
    }
  }
  if (a < lo || b > hi) return false;
  for (int v = a; v <= b; v += step) bits[static_cast<std::size_t>(v)] = true;
  return true;
}

bool apply_field(const std::string& token, int lo, int hi, std::array<bool, 60>& bits) {
  if (token.empty()) return false;
  std::size_t start = 0;
  while (true) {
    auto comma = token.find(',', start);
    std::string part = token.substr(start, comma == std::string::npos ? comma : comma - start);
    if (!apply_part(part, lo, hi, bits)) return false;
    if (comma == std::string::npos) break;
    start = comma + 1;
  }
  return true;
}

std::chrono::system_clock::time_point wall_of(TimePoint now) {
  using namespace std::chrono;
  auto offset = duration_cast<system_clock::duration>(now - Clock::now());
  return system_clock::now() + offset;
}

}  // namespace

bool parse_cron(const std::string& expression, CronFields& out) {
  std::istringstream in(expression);
  std::string tokens[5];
  for (auto& token : tokens) {
    if (!(in >> token)) return false;
  }
  std::string extra;
  if (in >> extra) return false;

  CronFields f;
  const int lows[5] = {0, 0, 1, 1, 0};
  const int highs[5] = {59, 23, 31, 12, 6};
  for (int i = 0; i < 5; ++i) {
    if (!apply_field(tokens[i], lows[i], highs[i], f.match[i])) return false;
  }
  f.dom_any = (tokens[2] == "*");
  f.dow_any = (tokens[4] == "*");
  out = f;
  return true;
}

std::optional<std::chrono::system_clock::time_point>
next_cron_after(const CronFields& f, std::chrono::system_clock::time_point after) {
  using namespace std::chrono;

  auto minute = floor<minutes>(after);
  auto horizon = minute + hours{24 * 366 * 4};

  for (auto t = minute + minutes{1}; t <= horizon; t += minutes{1}) {
    auto day = floor<days>(t);
    year_month_day ymd{day};
    if (!ymd.ok()) continue;

    unsigned month = static_cast<unsigned>(ymd.month());
    unsigned dom = static_cast<unsigned>(ymd.day());
    unsigned dow = static_cast<unsigned>(weekday{day}.c_encoding());

    if (!f.match[3][month]) continue;
    bool dom_ok = f.match[2][dom];
    bool dow_ok = f.match[4][dow];

    if (f.dom_any && f.dow_any) {
      // no day restriction
    } else if (f.dom_any) {
      if (!dow_ok) continue;
    } else if (f.dow_any) {
      if (!dom_ok) continue;
    } else if (!dom_ok && !dow_ok) {
      continue;  // traditional cron: OR when both day fields are restricted
    }

    auto tod = hh_mm_ss{t - day};
    unsigned hour = static_cast<unsigned>(tod.hours().count());
    unsigned min = static_cast<unsigned>(tod.minutes().count());
    if (!f.match[1][hour] || !f.match[0][min]) continue;
    return t;
  }
  return std::nullopt;
}

std::optional<Duration> cron_delay(const std::string& expression, TimePoint now) {
  CronFields f;
  if (!parse_cron(expression, f)) return std::nullopt;

  auto wall = wall_of(now);
  auto next = next_cron_after(f, wall);
  if (!next) return std::nullopt;

  auto delta = *next - wall;
  if (delta <= std::chrono::system_clock::duration::zero()) return std::nullopt;
  return duration_cast<Duration>(delta);
}

}  // namespace sched