#include "postgres_job_source.hpp"

#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

#include "clock_bridge.hpp"

namespace sched {
namespace {

const char* kSchema = R"SQL(
CREATE TABLE IF NOT EXISTS jobs (
  id          BIGSERIAL PRIMARY KEY,
  name        TEXT NOT NULL,
  kind        TEXT NOT NULL,
  payload     BYTEA NOT NULL,
  run_at_us   BIGINT NOT NULL,
  cron_expr   TEXT,
  retries     INT NOT NULL DEFAULT 0,
  attempts    INT NOT NULL DEFAULT 0,
  status      TEXT NOT NULL DEFAULT 'pending',
  claim_token TEXT,
  leased_us   BIGINT
);
CREATE INDEX IF NOT EXISTS jobs_due_idx ON jobs (status, run_at_us, id);
)SQL";


bool command_ok(PGresult* r) {
  return r != nullptr && PQresultStatus(r) == PGRES_COMMAND_OK;
}

bool tuples_ok(PGresult* r) {
  return r != nullptr && PQresultStatus(r) == PGRES_TUPLES_OK;
}

std::vector<std::byte> payload_from_bytea(const char* text) {
  if (!text) return {};
  size_t n = 0;
  unsigned char* raw =
      PQunescapeBytea(reinterpret_cast<const unsigned char*>(text), &n);
  if (!raw) return {};
  std::vector<std::byte> out(n);
  for (size_t i = 0; i < n; ++i) out[i] = static_cast<std::byte>(raw[i]);
  PQfreemem(raw);
  return out;
}

}  // namespace

PostgresJobSource::PostgresJobSource(const std::string& dsn) : dsn_(dsn) {
  ensure_connection();
}

PostgresJobSource::~PostgresJobSource() {
  if (conn_) PQfinish(conn_);
}

bool PostgresJobSource::healthy() const {
  return conn_ != nullptr && PQstatus(conn_) == CONNECTION_OK;
}

void PostgresJobSource::ensure_connection() {
  if (conn_ && PQstatus(conn_) == CONNECTION_OK) return;
  if (conn_) PQfinish(conn_);
  conn_ = PQconnectdb(dsn_.c_str());
}

bool PostgresJobSource::setup_schema(const std::string& dsn) {
  PGconn* conn = PQconnectdb(dsn.c_str());
  if (!conn || PQstatus(conn) != CONNECTION_OK) {
    if (conn) PQfinish(conn);
    return false;
  }
  PGresult* r = PQexec(conn, kSchema);
  bool ok = command_ok(r);
  if (r) PQclear(r);
  PQfinish(conn);
  return ok;
}

bool PostgresJobSource::clear() {
  ensure_connection();
  if (!healthy()) return false;
  PGresult* r = PQexec(conn_, "DELETE FROM jobs");
  bool ok = command_ok(r);
  if (r) PQclear(r);
  return ok;
}

std::optional<std::uint64_t> PostgresJobSource::enqueue(const Task& task,
                                                        TimePoint due) {
  ensure_connection();
  if (!healthy()) return std::nullopt;

  const char* kind = task.kind == TaskKind::Immediate   ? "immediate"
                     : task.kind == TaskKind::FixedTime ? "fixed-time"
                                                        : "cron";
  std::string run_us = std::to_string(to_us(wall_of(due)));
  std::string retries = std::to_string(task.retries);
  const char* payload =
      task.payload.data.empty()
          ? ""
          : reinterpret_cast<const char*>(task.payload.data.data());

  const char* values[6] = {
      task.payload.name.c_str(),
      kind,
      payload,
      run_us.c_str(),
      task.cron ? task.cron->expression.c_str() : nullptr,
      retries.c_str(),
  };
  int lengths[6] = {
      static_cast<int>(task.payload.name.size()),
      static_cast<int>(std::strlen(kind)),
      static_cast<int>(task.payload.data.size()),
      static_cast<int>(run_us.size()),
      0,
      static_cast<int>(retries.size()),
  };
  int formats[6] = {0, 0, 1, 0, 0, 0};

  PGresult* r = PQexecParams(
      conn_,
      "INSERT INTO jobs (name, kind, payload, run_at_us, cron_expr, retries) "
      "VALUES ($1, $2, $3::bytea, $4::bigint, $5, $6) RETURNING id",
      6, nullptr, values, lengths, formats, 0);
  if (!tuples_ok(r) || PQntuples(r) == 0) {
    if (r) PQclear(r);
    return std::nullopt;
  }
  auto id = static_cast<std::uint64_t>(std::stoull(PQgetvalue(r, 0, 0)));
  PQclear(r);
  return id;
}

std::optional<Claim> PostgresJobSource::pull_due(TimePoint now) {
  ensure_connection();
  if (!healthy()) return std::nullopt;

  const auto wall = wall_of(now);
  std::string at_us = std::to_string(to_us(wall));
  std::string lease_us = std::to_string(to_us(wall + std::chrono::seconds(30)));

  const char* values[2] = {at_us.c_str(), lease_us.c_str()};
  PGresult* r = PQexecParams(conn_, R"SQL(
WITH picked AS (
  SELECT id FROM jobs
  WHERE (
    status IN ('pending', 'ready')
    AND run_at_us <= $1::bigint
    AND (leased_us IS NULL OR leased_us <= $1::bigint)
  ) OR (
    status = 'running'
    AND leased_us IS NOT NULL
    AND leased_us <= $1::bigint
  )
  ORDER BY run_at_us, id
  FOR UPDATE SKIP LOCKED
  LIMIT 1
)
UPDATE jobs j
SET status = 'running',
    claim_token = 'xid:' || pg_current_xact_id()::text,
    leased_us = $2::bigint
FROM picked p
WHERE j.id = p.id
RETURNING j.id, j.name, j.kind, j.payload, j.run_at_us,
          j.cron_expr, j.retries, j.attempts, j.claim_token;
)SQL",
                             2, nullptr, values, nullptr, nullptr, 0);

  if (!r || PQresultStatus(r) != PGRES_TUPLES_OK || PQntuples(r) == 0) {
    if (r) PQclear(r);
    return std::nullopt;
  }

  Task t;
  t.id = static_cast<std::uint64_t>(std::stoull(PQgetvalue(r, 0, 0)));
  t.payload.name = PQgetvalue(r, 0, 1);

  std::string kind = PQgetvalue(r, 0, 2);
  t.kind = kind == "fixed-time" ? TaskKind::FixedTime
           : kind == "cron"     ? TaskKind::Cron
                                : TaskKind::Immediate;

  if (!PQgetisnull(r, 0, 3)) {
    t.payload.data = payload_from_bytea(PQgetvalue(r, 0, 3));
  }

  std::int64_t run_us = std::stoll(PQgetvalue(r, 0, 4));
  if (t.kind == TaskKind::FixedTime) {
    t.run_at = steady_of(from_us(run_us), now);
  }

  if (!PQgetisnull(r, 0, 5)) {
    t.cron = CronSpec{PQgetvalue(r, 0, 5)};
  }

  t.retries = std::stoi(PQgetvalue(r, 0, 6));
  int attempts = std::stoi(PQgetvalue(r, 0, 7));
  std::string token = PQgetvalue(r, 0, 8);

  Claim claim{t, token, attempts};
  PQclear(r);
  return claim;
}

bool PostgresJobSource::ack(const Claim& claim) {
  ensure_connection();
  if (!healthy()) return false;
  std::string id = std::to_string(claim.task.id);
  const char* values[2] = {id.c_str(), claim.token.c_str()};
  PGresult* r = PQexecParams(
      conn_,
      "UPDATE jobs SET status='done', claim_token=NULL, leased_us=NULL "
      "WHERE id=$1::bigint AND claim_token=$2",
      2, nullptr, values, nullptr, nullptr, 0);
  bool ok = command_ok(r) && std::string(PQcmdTuples(r)) == "1";
  if (r) PQclear(r);
  return ok;
}

bool PostgresJobSource::release(const Claim& claim, TimePoint retry_at) {
  ensure_connection();
  if (!healthy()) return false;

  std::string id = std::to_string(claim.task.id);
  std::string run_us = std::to_string(to_us(wall_of(retry_at)));
  const char* values[3] = {id.c_str(), claim.token.c_str(), run_us.c_str()};

  PGresult* r = PQexecParams(
      conn_,
      "UPDATE jobs SET status='pending', claim_token=NULL, leased_us=NULL, "
      "run_at_us=$3::bigint, attempts=attempts+1 "
      "WHERE id=$1::bigint AND claim_token=$2",
      3, nullptr, values, nullptr, nullptr, 0);
  bool ok = command_ok(r) && std::string(PQcmdTuples(r)) == "1";
  if (r) PQclear(r);
  return ok;
}

bool PostgresJobSource::dead_letter(const Claim& claim) {
  ensure_connection();
  if (!healthy()) return false;

  std::string id = std::to_string(claim.task.id);
  const char* values[2] = {id.c_str(), claim.token.c_str()};
  PGresult* r = PQexecParams(
      conn_,
      "UPDATE jobs SET status='dead', claim_token=NULL, leased_us=NULL, "
      "attempts=attempts+1 WHERE id=$1::bigint AND claim_token=$2",
      2, nullptr, values, nullptr, nullptr, 0);
  bool ok = command_ok(r) && std::string(PQcmdTuples(r)) == "1";
  if (r) PQclear(r);
  return ok;
}

}  // namespace sched
