ALTER TABLE outbox_events
  ADD COLUMN attempts int NOT NULL DEFAULT 0,
  ADD COLUMN next_attempt_at timestamptz NOT NULL DEFAULT now();
--;;
CREATE INDEX outbox_events_pending ON outbox_events (next_attempt_at) WHERE delivered_at IS NULL;
--;;
ALTER TABLE api_clients ADD COLUMN webhook_url text, ADD COLUMN webhook_secret_enc bytea;
--;;
DROP TABLE webhooks;
