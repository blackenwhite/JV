#include "task.hpp"

#include <chrono>
#include <iostream>

int main() {
    using namespace sched;

    auto now = Clock::now();

    Task a = make_immediate("hello", {});
    a.id = 1;

    Task b = make_fixed("backup", {}, now + std::chrono::seconds(5));
    b.id = 2;

    Task c = make_cron("heartbeat", {}, "*/5 * * * *");
    c.id = 3;

    for (const Task& t : {a, b, c}) {
        std::cout << describe(t) << " valid=" << (valid(t) ? "yes" : "no") << '\n';
    }
}