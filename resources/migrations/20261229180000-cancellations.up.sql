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
--;;
CREATE UNIQUE INDEX cancellations_one_open ON cancellations (issuance_id) WHERE status = 'requested';
--;;
CREATE INDEX cancellations_issuance ON cancellations (issuance_id, requested_at);
--;;
DROP INDEX issuances_unfinished;
--;;
CREATE INDEX issuances_unfinished ON issuances (updated_at)
  WHERE status IN ('received', 'signed', 'sent', 'retrying', 'cancel-requested');
--;;
ALTER TABLE issuance_documents DROP CONSTRAINT issuance_documents_kind_check;
--;;
ALTER TABLE issuance_documents ADD CONSTRAINT issuance_documents_kind_check
  CHECK (kind IN ('dps', 'nfse', 'cancellation'));
