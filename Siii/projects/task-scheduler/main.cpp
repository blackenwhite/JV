#include <chrono>
#include <iostream>

#include "scheduler.hpp"

int main() {
  using namespace sched;
  using namespace std::chrono;

  const TimePoint base{};
  Scheduler s;

  Task now_task = make_immediate("print-now", {});
  now_task.id = 1;
  Task later = make_fixed("print-later", {}, base + seconds(5));
  later.id = 2;
  Task tick = make_cron("heartbeat", {}, "* * * * *");
  tick.id = 3;

  s.add(now_task, base);
  s.add(later, base);
  s.add(tick, base);

  auto print = [](const Task& t) {
    std::cout << "running " << describe(t) << '\n';
  };

  std::cout << "at base: " << s.run_due(base, print) << " job(s)\n";
  std::cout << "just before due: " << s.run_due(base + seconds(4), print) << " job(s)\n";
  std::cout << "at due: " << s.run_due(base + seconds(5), print) << " job(s)\n";
  std::cout << "one minute later: " << s.run_due(base + seconds(65), print) << " job(s)\n";
}