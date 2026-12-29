# Modelo de dados — kubo_nfse

> Primeira versão, a ser ajustada quando os leiautes oficiais forem confirmados (ver [roadmap](roadmap.md)). Decisões em [ADR-0003](adr/0003-modelo-de-dados.md), [ADR-0009](adr/0009-xml-cifrado-no-cloudflare-r2.md), [ADR-0005](adr/0005-fila-e-outbox-no-postgres.md) e [ADR-0007](adr/0007-custodia-do-certificado-a1.md).

## Diagrama

```
api_clients ─┬─< taxpayers ─┬─< certificates ─┬─< certificate_usage
             │              │                 └── certificate_secrets
             │              ├─< issuances ─┬─< issuance_events
             │              │              ├─< issuance_documents
             │              │              └─< cancellations
             │              ├─< capture_cursors
             │              └─< fiscal_documents
             ├── webhooks
             └─< outbox_events
jobs · dps_counters · municipalities
archived_xmls (XMLs, no banco ou no R2) ◄── issuance_documents, fiscal_documents
```

## Esquema (rascunho SQL)

```sql
-- Clientes de API (o Kubo é o primeiro)
CREATE TABLE api_clients (
  id                    uuid PRIMARY KEY,
  name                  text NOT NULL,
  api_key_hash          bytea NOT NULL UNIQUE,
  created_at            timestamptz NOT NULL DEFAULT now(),
  disabled_at           timestamptz
);

-- Um webhook por cliente
CREATE TABLE webhooks (
  api_client_id         uuid PRIMARY KEY REFERENCES api_clients(id),
  url                   text NOT NULL,
  secret_enc            bytea NOT NULL,     -- cifrado com a chave pública do worker
  created_at            timestamptz NOT NULL DEFAULT now(),
  last_delivered_at     timestamptz,
  last_failed_at        timestamptz,
  last_failure          text
);

-- Contribuintes
CREATE TABLE taxpayers (
  id                    uuid PRIMARY KEY,
  api_client_id         uuid NOT NULL REFERENCES api_clients(id),
  document              text NOT NULL CHECK (document ~ '^[0-9A-Z]{11}$|^[0-9A-Z]{14}$'), -- CPF ou CNPJ (alfanumérico, NT009), maiúsculas
  document_type         text NOT NULL CHECK (document_type IN ('cpf','cnpj')),
  municipal_registration text,
  municipality_code     char(7) NOT NULL,   -- IBGE
  legal_name            text NOT NULL,
  simples_nacional      text NOT NULL,      -- not_opted | mei | me_epp (opSimpNac) 🟢
  special_tax_regime    text NOT NULL,      -- none | cooperative | … (regEspTrib) 🟢
  created_at            timestamptz NOT NULL DEFAULT now(),
  UNIQUE (api_client_id, document)
);

-- Certificados A1 (ADR-0007)
-- Metadados do certificado. O conteúdo fica em certificate_secrets, só enquanto está ativo.
CREATE TABLE certificates (
  id                uuid PRIMARY KEY,
  taxpayer_id       uuid NOT NULL REFERENCES taxpayers (id),
  status            text NOT NULL DEFAULT 'pending'
                      CHECK (status IN ('pending', 'active', 'rejected', 'revoked')),
  can_query         boolean NOT NULL,
  can_sign          boolean NOT NULL,
  upload_enc        bytea,             -- cifrado com a chave pública do worker até a conferência
  rejection_reason  text,
  subject           text,
  serial_number     text,
  not_before        timestamptz,
  not_after         timestamptz,
  created_at        timestamptz NOT NULL DEFAULT now(),
  activated_at      timestamptz,
  revoked_at        timestamptz,
  CHECK (can_query OR can_sign),
  CHECK ((status = 'pending') = (upload_enc IS NOT NULL)),
  CHECK (status <> 'active' OR not_after IS NOT NULL)
);
CREATE UNIQUE INDEX certificates_one_active ON certificates (taxpayer_id) WHERE status = 'active';
CREATE UNIQUE INDEX certificates_one_pending ON certificates (taxpayer_id) WHERE status = 'pending';
-- Só o cofre (integrations/vault) lê e grava aqui. Revogar apaga a linha.
CREATE TABLE certificate_secrets (
  certificate_id    uuid PRIMARY KEY REFERENCES certificates (id),
  key_id            text NOT NULL,
  dek_enc           bytea NOT NULL,
  pfx_enc           bytea NOT NULL,
  password_enc      bytea NOT NULL
);
CREATE TABLE certificate_usage (
  id                bigserial PRIMARY KEY,
  certificate_id    uuid NOT NULL REFERENCES certificates (id),
  purpose           text NOT NULL CHECK (purpose IN ('sign_dps', 'sign_event', 'mtls_sefin', 'mtls_adn')),
  reference         text,
  result            text NOT NULL CHECK (result IN ('ok', 'error')),
  at                timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX certificate_usage_certificate ON certificate_usage (certificate_id, id);
-- Um gatilho recusa UPDATE, DELETE e TRUNCATE em certificate_usage.

-- Emissões
-- Por documento, e não por contribuinte: a Sefin identifica a DPS por documento, série e número, e a
-- mesma empresa pode estar cadastrada por dois clientes de API.
CREATE TABLE dps_counters (
  environment      text NOT NULL,
  document         text NOT NULL,
  series           int NOT NULL,
  last_number      bigint NOT NULL,
  PRIMARY KEY (environment, document, series)
);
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
CREATE INDEX issuances_unfinished ON issuances (updated_at)
  WHERE status IN ('received', 'signed', 'sent', 'retrying', 'cancel-requested');
CREATE TABLE issuance_events (
  id               bigserial PRIMARY KEY,
  issuance_id      uuid NOT NULL REFERENCES issuances (id),
  from_status      text,
  to_status        text NOT NULL,
  detail           jsonb,
  at               timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX issuance_events_issuance ON issuance_events (issuance_id, id);
-- Um gatilho recusa UPDATE, DELETE e TRUNCATE em issuance_events.

-- XML comprimido e cifrado (ADR-0009). Fica em `content` até estar no R2; depois, só lá.
CREATE TABLE archived_xmls (
  id               uuid PRIMARY KEY,
  taxpayer_id      uuid NOT NULL REFERENCES taxpayers (id),
  environment      text NOT NULL CHECK (environment IN ('homologation', 'production')),
  xml_hash         char(64) NOT NULL,        -- SHA-256 do XML original
  size_bytes       int NOT NULL,             -- do XML original
  key_id           text NOT NULL,            -- chave mestra que cifrou `dek_enc`
  dek_enc          bytea NOT NULL,           -- sem ela, o objeto no R2 não abre
  object_hash      char(64) NOT NULL UNIQUE, -- SHA-256 do conteúdo cifrado; dá nome ao objeto
  content          bytea,
  archived_at      timestamptz,
  verified_at      timestamptz,              -- última vez que foi lido do R2 e conferido
  created_at       timestamptz NOT NULL DEFAULT now(),
  CHECK ((content IS NULL) = (archived_at IS NOT NULL))
);

CREATE TABLE issuance_documents (
  issuance_id      uuid NOT NULL REFERENCES issuances (id),
  kind             text NOT NULL CHECK (kind IN ('dps', 'nfse', 'cancellation')),
  xml_id           uuid NOT NULL UNIQUE REFERENCES archived_xmls (id),
  created_at       timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (issuance_id, kind)
);

-- Uma linha por pedido: um cancelamento recusado pode ser pedido de novo.
CREATE TABLE cancellations (
  id               uuid PRIMARY KEY,
  issuance_id      uuid NOT NULL REFERENCES issuances (id),
  status           text NOT NULL DEFAULT 'requested'
                     CHECK (status IN ('requested', 'registered', 'rejected', 'failed')),
  reason           text NOT NULL CHECK (reason IN ('issuance_error', 'service_not_provided', 'other')),
  description      text NOT NULL,
  attempts         int NOT NULL DEFAULT 0, -- envios à Sefin
  rejection        jsonb,                  -- mensagens da Sefin
  failure_reason   text,
  requested_at     timestamptz NOT NULL,
  finished_at      timestamptz
);
CREATE UNIQUE INDEX cancellations_one_open ON cancellations (issuance_id) WHERE status = 'requested';
CREATE INDEX cancellations_issuance ON cancellations (issuance_id, requested_at);

-- Documentos fiscais (captura; o XML fica em archived_xmls)
CREATE TABLE fiscal_documents (
  id                    uuid PRIMARY KEY,
  taxpayer_id           uuid NOT NULL REFERENCES taxpayers(id),
  environment           text NOT NULL,
  kind                  text NOT NULL CHECK (kind IN ('dps','nfse','event')),
  role                  text NOT NULL CHECK (role IN ('provider','taker','intermediary','other')),
  source                text NOT NULL CHECK (source IN ('issued','captured','uploaded')),
  access_key            char(50),
  nsu                   bigint,
  issuance_id           uuid REFERENCES issuances(id),
  xml_id                uuid NOT NULL REFERENCES archived_xmls (id),
  issued_at             timestamptz,
  created_at            timestamptz NOT NULL DEFAULT now(),
  UNIQUE (taxpayer_id, environment, access_key, kind)
);

-- Cursor de captura no ADN
CREATE TABLE capture_cursors (
  taxpayer_id           uuid NOT NULL REFERENCES taxpayers(id),
  environment           text NOT NULL,
  last_nsu              bigint NOT NULL DEFAULT 0,
  next_allowed_at       timestamptz NOT NULL DEFAULT now(),
  status                text NOT NULL DEFAULT 'active',
  last_error            text,
  updated_at            timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (taxpayer_id, environment)
);

-- Fila de jobs (ADR-0005)
CREATE TABLE jobs (
  id                    bigserial PRIMARY KEY,
  queue                 text NOT NULL,
  kind                  text NOT NULL,
  payload               jsonb NOT NULL,
  state                 text NOT NULL DEFAULT 'available'
                          CHECK (state IN ('available','running','done','dead')),
  unique_key            text,
  attempts              int NOT NULL DEFAULT 0,
  max_attempts          int NOT NULL DEFAULT 20,
  run_at                timestamptz NOT NULL DEFAULT now(),
  locked_at             timestamptz,
  locked_by             text,
  last_error            text,
  created_at            timestamptz NOT NULL DEFAULT now(),
  finished_at           timestamptz
);
CREATE INDEX jobs_ready ON jobs (queue, run_at, id) WHERE state = 'available';
CREATE INDEX jobs_running ON jobs (locked_at) WHERE state = 'running';
CREATE UNIQUE INDEX jobs_unique ON jobs (unique_key) WHERE unique_key IS NOT NULL AND state IN ('available','running');

-- Outbox de eventos para webhooks e feed (ADR-0005, ADR-0006)
CREATE TABLE outbox_events (
  id                    bigserial PRIMARY KEY,   -- também é o cursor do feed
  event_id              uuid NOT NULL UNIQUE,
  api_client_id         uuid NOT NULL REFERENCES api_clients(id),
  type                  text NOT NULL,
  payload               jsonb NOT NULL,
  delivered_at          timestamptz,             -- novas tentativas ficam em jobs
  created_at            timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX outbox_events_feed ON outbox_events (api_client_id, id);

-- Referência: municípios, preenchida pelo administrador. Ausente = não verificado
CREATE TABLE municipalities (
  code                  char(7) PRIMARY KEY,     -- IBGE
  name                  text NOT NULL,
  state                 char(2) NOT NULL,
  national_issuer       boolean NOT NULL,        -- aderiu ao emissor nacional
  updated_at            timestamptz NOT NULL DEFAULT now()
);
```

## Invariantes

| Regra | Como é garantida |
|---|---|
| Mesma `Idempotency-Key` não gera duas emissões | `UNIQUE (api_client_id, environment, idempotency_key)` |
| Número da DPS nunca se repete | `UNIQUE (environment, dps_id)` + contador atômico em `dps_counters`, por documento |
| Um certificado ativo por contribuinte | índice único parcial `certificates_one_active` |
| Histórico e auditoria imutáveis | gatilho no banco em `certificate_usage` e `issuance_events` |
| Mudança de estado sempre notificada | `issuances` + `issuance_events` + `outbox_events` na mesma transação |
| Leitor do feed não pula eventos | `outbox/record!` bloqueia por cliente até o fim da transação: ids ficam visíveis em ordem |
| Só quem detém a reserva encerra um job | `UPDATE` condicionado a `locked_by` e `attempts` |
| XML nunca alterado | objeto no R2 endereçado pelo SHA-256 do conteúdo cifrado, `PUT` condicional sem sobrescrita, AAD com o hash do original (ADR-0009) |
| Isolamento entre clientes | todo comando/consulta recebe o `api_client_id` autenticado e filtra por ele |

## Pontos a confirmar nos leiautes oficiais
- 🟢 `dps_id` (45) e chave de acesso (50, com letras): confirmados no XSD 1.02 ([specs](specs/identificadores.md)).
- 🟢 Regime tributário: `opSimpNac` e `regEspTrib` ficam no contribuinte; `regApTribSN` é informado a cada emissão (`TCRegTrib`).
- 🔴 Campos de IBS/CBS que precisam virar colunas (hoje ficam em `input`).
