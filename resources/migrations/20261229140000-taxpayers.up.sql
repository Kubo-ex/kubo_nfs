CREATE TABLE taxpayers (
  id                      uuid PRIMARY KEY,
  api_client_id           uuid NOT NULL REFERENCES api_clients (id),
  document                text NOT NULL,
  document_type           text NOT NULL,
  municipal_registration  text,
  municipality_code       char(7) NOT NULL CHECK (municipality_code ~ '^[0-9]{7}$'),
  legal_name              text NOT NULL,
  simples_nacional        text NOT NULL CHECK (simples_nacional IN ('not_opted', 'mei', 'me_epp')),
  special_tax_regime      text NOT NULL CHECK (special_tax_regime IN (
                            'none', 'cooperative', 'estimate', 'municipal_microenterprise', 'notary',
                            'self_employed', 'professional_partnership', 'other')),
  environment             text NOT NULL CHECK (environment IN ('homologation', 'production')),
  created_at              timestamptz NOT NULL DEFAULT now(),
  UNIQUE (api_client_id, document, environment),
  CHECK ((document_type = 'cpf' AND document ~ '^[0-9]{11}$')
      OR (document_type = 'cnpj' AND document ~ '^[0-9A-Z]{12}[0-9]{2}$'))
);
