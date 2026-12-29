-- Por documento, e não por contribuinte: a Sefin identifica a DPS por documento, série e número, e a
-- mesma empresa pode estar cadastrada por dois clientes de API.
CREATE TABLE dps_counters (
  environment      text NOT NULL,
  document         text NOT NULL,
  series           int NOT NULL,
  last_number      bigint NOT NULL,
  PRIMARY KEY (environment, document, series)
);
--;;
CREATE TABLE issuances (
  id               uuid PRIMARY KEY,
  api_client_id    uuid NOT NULL REFERENCES api_clients (id),
  taxpayer_id      uuid NOT NULL REFERENCES taxpayers (id),
  environment      text NOT NULL CHECK (environment IN ('homologation', 'production')),
  idempotency_key  text NOT NULL,
  status           text NOT NULL CHECK (status IN (
                     'received', 'signed', 'sent', 'retrying', 'authorized', 'rejected', 'failed',
                     'cancel-requested', 'canceled', 'substituted')),
  input            jsonb NOT NULL, -- pedido validado
  taxpayer         jsonb NOT NULL, -- dados do contribuinte no momento do pedido
  dps_id           text NOT NULL,
  series           int NOT NULL,
  number           bigint NOT NULL,
  issued_at        timestamptz NOT NULL,
  attempts         int NOT NULL DEFAULT 0, -- envios à Sefin
  access_key       text,
  nfse_number      text,
  rejection        jsonb,          -- mensagens da Sefin
  failure_reason   text,
  authorized_at    timestamptz,
  created_at       timestamptz NOT NULL DEFAULT now(),
  updated_at       timestamptz NOT NULL DEFAULT now(),
  UNIQUE (api_client_id, environment, idempotency_key),
  UNIQUE (environment, dps_id),
  UNIQUE (environment, access_key),
  CHECK (status NOT IN ('authorized', 'cancel-requested', 'canceled', 'substituted') OR access_key IS NOT NULL)
);
--;;
CREATE INDEX issuances_unfinished ON issuances (updated_at)
  WHERE status IN ('received', 'signed', 'sent', 'retrying');
--;;
CREATE TABLE issuance_events (
  id               bigserial PRIMARY KEY,
  issuance_id      uuid NOT NULL REFERENCES issuances (id),
  from_status      text,
  to_status        text NOT NULL,
  detail           jsonb,
  at               timestamptz NOT NULL DEFAULT now()
);
--;;
CREATE INDEX issuance_events_issuance ON issuance_events (issuance_id, id);
--;;
CREATE FUNCTION issuance_events_is_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'issuance_events só aceita inserção';
END $$;
--;;
CREATE TRIGGER issuance_events_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON issuance_events
  FOR EACH STATEMENT EXECUTE FUNCTION issuance_events_is_append_only();
--;;
-- Provisório: os XMLs vão para o R2, cifrados, quando o ADR-0009 for implementado.
CREATE TABLE issuance_documents (
  issuance_id      uuid NOT NULL REFERENCES issuances (id),
  kind             text NOT NULL CHECK (kind IN ('dps', 'nfse')),
  xml              bytea NOT NULL,
  created_at       timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (issuance_id, kind)
);
