CREATE TABLE outbox_events (
  id               bigserial PRIMARY KEY, -- também é o cursor do feed
  event_id         uuid NOT NULL UNIQUE,
  api_client_id    uuid NOT NULL REFERENCES api_clients (id),
  type             text NOT NULL,
  payload          jsonb NOT NULL,
  attempts         int NOT NULL DEFAULT 0,
  next_attempt_at  timestamptz NOT NULL DEFAULT now(),
  delivered_at     timestamptz,
  created_at       timestamptz NOT NULL DEFAULT now()
);
--;;
CREATE INDEX outbox_events_feed ON outbox_events (api_client_id, id);
--;;
CREATE INDEX outbox_events_pending ON outbox_events (next_attempt_at) WHERE delivered_at IS NULL;
