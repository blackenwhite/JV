#include "task.hpp"

#include <iostream>
#include <string>
#include <vector>

namespace {
int failures = 0;

#define CHECK(expr)                                                      \
    do {                                                                 \
        if (!(expr)) {                                                   \
            std::cerr << "FAIL line " << __LINE__ << ": " #expr << '\n'; \
            ++failures;                                                  \
        }                                                                \
    } while (false)
} // namespace

int main() {
    using namespace sched;

    // Checks that an immediate task keeps its name and payload bytes intact.
    {
        std::vector<std::byte> data{std::byte{1}, std::byte{2}};
        Task t = make_immediate("alpha", data);
        CHECK(t.kind == TaskKind::Immediate);
        CHECK(t.payload.name == "alpha");
        CHECK(t.payload.data.size() == 2);
        CHECK(valid(t));
    }

    // Checks that a fixed-time task is rejected without a run time and accepted with one.
    {
        Task t = make_immediate("x", {});
        t.kind = TaskKind::FixedTime;
        CHECK(!valid(t));
        t.run_at = Clock::now();
        CHECK(valid(t));
    }

    // Checks that a cron task is rejected when its expression is missing or empty.
    {
        Task t = make_cron("tick", {}, "");
        CHECK(!valid(t));
        t.cron->expression = "* * * * *";
        CHECK(valid(t));
    }

    // Checks that describe reports the id, name, and payload byte count.
    {
        Task t = make_immediate("gamma", {std::byte{7}});
        t.id = 42;
        std::string s = describe(t);
        CHECK(s.find("Task#42") != std::string::npos);
        CHECK(s.find("gamma") != std::string::npos);
        CHECK(s.find("1 bytes") != std::string::npos);
    }

    if (failures != 0) {
        std::cerr << failures << " check(s) failed\n";
        return 1;
    }
    std::cout << "all task-format checks passed\n";
    return 0;
}