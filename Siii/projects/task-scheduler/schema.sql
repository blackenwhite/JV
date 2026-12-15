CREATE TABLE IF NOT EXISTS jobs (
  id          BIGSERIAL PRIMARY KEY,
  name        TEXT NOT NULL,
  kind        TEXT NOT NULL,           -- immediate | fixed-time | cron
  payload     BYTEA NOT NULL,
  run_at_us   BIGINT NOT NULL,         -- wall-clock microseconds since epoch
  cron_expr   TEXT,
  retries     INT NOT NULL DEFAULT 0,
  attempts    INT NOT NULL DEFAULT 0,
  status      TEXT NOT NULL DEFAULT 'pending',
  claim_token TEXT,
  leased_us   BIGINT
);

CREATE INDEX IF NOT EXISTS jobs_due_idx ON jobs (status, run_at_us, id);