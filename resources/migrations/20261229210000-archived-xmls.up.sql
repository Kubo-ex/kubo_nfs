-- O formato antigo guardava o XML em claro, e o SQL não tem a chave para cifrar.
DO $$ BEGIN
  IF EXISTS (SELECT FROM issuance_documents) THEN
    RAISE EXCEPTION 'há XMLs no formato antigo em issuance_documents: guarde uma cópia e esvazie a tabela antes de migrar';
  END IF;
END $$;
--;;
-- XML comprimido e cifrado (ADR-0009). Fica em `content` até estar no R2; depois, só lá.
CREATE TABLE archived_xmls (
  id             uuid PRIMARY KEY,
  taxpayer_id    uuid NOT NULL REFERENCES taxpayers (id),
  environment    text NOT NULL CHECK (environment IN ('homologation', 'production')),
  xml_hash       char(64) NOT NULL,        -- SHA-256 do XML original
  size_bytes     int NOT NULL,             -- do XML original
  key_id         text NOT NULL,            -- chave mestra que cifrou `dek_enc`
  dek_enc        bytea NOT NULL,           -- sem ela, o objeto no R2 não abre
  object_hash    char(64) NOT NULL UNIQUE, -- SHA-256 do conteúdo cifrado; dá nome ao objeto
  content        bytea,
  archived_at    timestamptz,
  verified_at    timestamptz,              -- última vez que foi lido do R2 e conferido
  created_at     timestamptz NOT NULL DEFAULT now(),
  CHECK ((content IS NULL) = (archived_at IS NOT NULL))
);
--;;
CREATE INDEX archived_xmls_pending ON archived_xmls (created_at) WHERE content IS NOT NULL;
--;;
CREATE INDEX archived_xmls_verification ON archived_xmls (verified_at) WHERE content IS NULL;
--;;
ALTER TABLE issuance_documents
  DROP COLUMN xml,
  ADD COLUMN xml_id uuid NOT NULL UNIQUE REFERENCES archived_xmls (id);
