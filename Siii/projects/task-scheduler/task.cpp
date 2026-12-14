#include "task.hpp"

#include <sstream>
#include <utility>

namespace sched {

std::string to_string(TaskKind kind) {
	switch(kind) {
	case sched::TaskKind::Immediate: return "immediate";
	case sched::TaskKind::FixedTime: return "fixed-time";
	case TaskKind::Cron: return "cron";
	}
	return "unknown";
}

namespace {

Task make_base(std::string name, std::vector<std::byte> data, TaskKind kind) {
    Task t;
    t.kind = kind;
    t.payload.name = std::move(name);
    t.payload.data = std::move(data);
    return t;
}

} // namespace

Task make_immediate(std::string name, std::vector<std::byte> data) {
    return make_base(std::move(name), std::move(data), TaskKind::Immediate);
}

Task make_fixed(std::string name, std::vector<std::byte> data, TimePoint at) {
    Task t = make_base(std::move(name), std::move(data), TaskKind::FixedTime);
    t.run_at = at;
    return t;
}

Task make_cron(std::string name, std::vector<std::byte> data, std::string expression) {
    Task t = make_base(std::move(name), std::move(data), TaskKind::Cron);
    t.cron = CronSpec{std::move(expression)};
    return t;
}

bool valid(const Task& t) {
    if (t.payload.name.empty()) return false;
    switch (t.kind) {
        case TaskKind::Immediate:
            return !t.run_at.has_value() && !t.cron.has_value();
        case TaskKind::FixedTime:
            return t.run_at.has_value() && !t.cron.has_value();
        case TaskKind::Cron:
            return !t.run_at.has_value() && t.cron.has_value() && !t.cron->expression.empty();
    }
    return false;
}

std::string describe(const Task& t) {
    std::ostringstream os;
    os << "Task#" << t.id << " [" << to_string(t.kind) << "] " << t.payload.name
       << " (" << t.payload.data.size() << " bytes)";
    if (t.run_at) {
        auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(
            t.run_at->time_since_epoch()).count();
        os << " @ " << ms << "ms";
    }
    if (t.cron) os << " cron='" << t.cron->expression << "'";
    os << " retries=" << t.retries;
    return os.str();
}

} // namespace sched