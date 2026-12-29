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
--;;
CREATE UNIQUE INDEX certificates_one_active ON certificates (taxpayer_id) WHERE status = 'active';
--;;
CREATE UNIQUE INDEX certificates_one_pending ON certificates (taxpayer_id) WHERE status = 'pending';
--;;
-- Só o cofre (integrations/vault) lê e grava aqui. Revogar apaga a linha.
CREATE TABLE certificate_secrets (
  certificate_id    uuid PRIMARY KEY REFERENCES certificates (id),
  key_id            text NOT NULL,
  dek_enc           bytea NOT NULL,
  pfx_enc           bytea NOT NULL,
  password_enc      bytea NOT NULL
);
--;;
CREATE TABLE certificate_usage (
  id                bigserial PRIMARY KEY,
  certificate_id    uuid NOT NULL REFERENCES certificates (id),
  purpose           text NOT NULL CHECK (purpose IN ('sign_dps', 'sign_event', 'mtls_sefin', 'mtls_adn')),
  reference         text,
  result            text NOT NULL CHECK (result IN ('ok', 'error')),
  at                timestamptz NOT NULL DEFAULT now()
);
--;;
CREATE INDEX certificate_usage_certificate ON certificate_usage (certificate_id, id);
--;;
CREATE FUNCTION certificate_usage_is_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'certificate_usage só aceita inserção';
END $$;
--;;
CREATE TRIGGER certificate_usage_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON certificate_usage
  FOR EACH STATEMENT EXECUTE FUNCTION certificate_usage_is_append_only();
