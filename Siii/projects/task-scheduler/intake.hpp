#pragma once

#include <cstdint>
#include <optional>

#include "job_source.hpp"

namespace sched {

class Intake {
 public:
  explicit Intake(JobSource& source);

  std::optional<std::uint64_t> submit(Task t);

 private:
  JobSource& source_;
};

}  // namespace sched
