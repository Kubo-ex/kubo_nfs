-- Lista preenchida pelo administrador, pela API. Um município ausente é desconhecido, não um "não".
CREATE TABLE municipalities (
  code             char(7) PRIMARY KEY CHECK (code ~ '^[0-9]{7}$'), -- IBGE
  name             text NOT NULL,
  state            char(2) NOT NULL,
  national_issuer  boolean NOT NULL,
  updated_at       timestamptz NOT NULL DEFAULT now()
);
