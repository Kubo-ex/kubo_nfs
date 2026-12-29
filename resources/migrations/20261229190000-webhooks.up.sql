-- Um webhook por cliente. O segredo é cifrado para o worker: a api não consegue lê-lo de volta.
CREATE TABLE webhooks (
  api_client_id      uuid PRIMARY KEY REFERENCES api_clients (id),
  url                text NOT NULL,
  secret_enc         bytea NOT NULL,
  created_at         timestamptz NOT NULL DEFAULT now(),
  last_delivered_at  timestamptz,
  last_failed_at     timestamptz,
  last_failure       text
);
--;;
ALTER TABLE api_clients DROP COLUMN webhook_url, DROP COLUMN webhook_secret_enc;
--;;
-- As novas tentativas ficam na fila (jobs), não no evento.
DROP INDEX outbox_events_pending;
--;;
ALTER TABLE outbox_events DROP COLUMN attempts, DROP COLUMN next_attempt_at;
