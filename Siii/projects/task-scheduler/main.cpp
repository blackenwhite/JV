#include <chrono>
#include <iostream>
#include <string>

#include "executor.hpp"
#include "job_puller.hpp"
#include "job_source.hpp"

int main() {
  using namespace sched;
  using namespace std::chrono;
  const TimePoint base{};

  InMemoryJobSource source;
  SimulatedExecutor executor(1, 3, 7);
  JobPuller puller(source, executor);

  for (std::uint64_t id : {1u, 2u, 3u}) {
    Task t = make_immediate("job-" + std::to_string(id), {});
    t.id = id;
    source.add(t, base + seconds(id));
  }

  auto show = [](const JobPuller::Stats& s) {
    std::cout << "pulled=" << s.pulled << " ok=" << s.succeeded
              << " acked=" << s.acked << " failed=" << s.failed
              << " released=" << s.released << '\n';
  };

  show(puller.run_once(base, 5));
  show(puller.run_once(base + seconds(2), 5));
  show(puller.run_once(base + seconds(3), 5));
}
