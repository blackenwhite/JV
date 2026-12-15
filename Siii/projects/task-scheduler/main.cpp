#include <chrono>
#include <iostream>

#include "executor.hpp"
#include "scheduler.hpp"

int main() {
  using namespace sched;
  using namespace std::chrono;

  const TimePoint base{};
  Scheduler s;
  SimulatedExecutor executor(1, 3, 7);

  Task a = make_immediate("alpha", {});
  a.id = 1;
  Task b = make_fixed("beta", {}, base + seconds(5));
  b.id = 2;
  Task tick = make_cron("heartbeat", {}, "* * * * *");
  tick.id = 3;

  s.add(a, base);
  s.add(b, base);
  s.add(tick, base);

  auto run = [&](const Task& t) {
    ExecResult r = executor.execute(t);
    std::cout << "running " << describe(t) << " -> "
              << (r.ok ? "ok" : "fail") << " in "
              << duration_cast<milliseconds>(r.elapsed).count() << "ms\n";
  };

  std::cout << "at base: " << s.run_due(base, run) << " job(s)\n";
  std::cout << "at due: " << s.run_due(base + seconds(5), run) << " job(s)\n";
  std::cout << "one minute later: " << s.run_due(base + seconds(65), run)
            << " job(s)\n";
}
