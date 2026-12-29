-- Falha, sem alterar nada, se já houver evento de cancelamento guardado: é documento fiscal.
ALTER TABLE issuance_documents DROP CONSTRAINT issuance_documents_kind_check;
--;;
ALTER TABLE issuance_documents ADD CONSTRAINT issuance_documents_kind_check CHECK (kind IN ('dps', 'nfse'));
--;;
DROP INDEX issuances_unfinished;
--;;
CREATE INDEX issuances_unfinished ON issuances (updated_at)
  WHERE status IN ('received', 'signed', 'sent', 'retrying');
--;;
DROP TABLE cancellations;
