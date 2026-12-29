CREATE TABLE jobs (
  id            bigserial PRIMARY KEY,
  queue         text NOT NULL,
  kind          text NOT NULL,
  payload       jsonb NOT NULL,
  state         text NOT NULL DEFAULT 'available'
                  CHECK (state IN ('available', 'running', 'done', 'dead')),
  unique_key    text,
  attempts      int NOT NULL DEFAULT 0,
  max_attempts  int NOT NULL DEFAULT 20 CHECK (max_attempts > 0),
  run_at        timestamptz NOT NULL DEFAULT now(),
  locked_at     timestamptz,
  locked_by     text,
  last_error    text,
  created_at    timestamptz NOT NULL DEFAULT now(),
  finished_at   timestamptz
);
--;;
CREATE INDEX jobs_ready ON jobs (queue, run_at, id) WHERE state = 'available';
--;;
CREATE INDEX jobs_running ON jobs (locked_at) WHERE state = 'running';
--;;
CREATE UNIQUE INDEX jobs_unique ON jobs (unique_key)
  WHERE unique_key IS NOT NULL AND state IN ('available', 'running');
