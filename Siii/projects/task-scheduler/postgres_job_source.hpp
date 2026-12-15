#pragma once

#include <libpq-fe.h>

#include <string>

#include "job_source.hpp"

namespace sched {

class PostgresJobSource : public JobSource {
 public:
  explicit PostgresJobSource(const std::string& dsn);
  ~PostgresJobSource() override;

  PostgresJobSource(const PostgresJobSource&) = delete;
  PostgresJobSource& operator=(const PostgresJobSource&) = delete;

  static bool setup_schema(const std::string& dsn);

  bool healthy() const;
  bool clear();
  bool enqueue(const Task& task, TimePoint at);

  std::optional<Claim> pull_due(TimePoint now) override;
  bool ack(const Claim& claim) override;
  bool release(const Claim& claim, TimePoint retry_at) override;
  bool dead_letter(const Claim& claim) override;

 private:
  void ensure_connection();

  std::string dsn_;
  PGconn* conn_{nullptr};
};

}  // namespace sched