CREATE TABLE api_clients (
  id                  uuid PRIMARY KEY,
  name                text NOT NULL,
  api_key_hash        bytea NOT NULL UNIQUE,
  webhook_url         text,
  webhook_secret_enc  bytea,
  created_at          timestamptz NOT NULL DEFAULT now(),
  disabled_at         timestamptz
);
