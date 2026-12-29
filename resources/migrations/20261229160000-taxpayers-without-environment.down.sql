ALTER TABLE taxpayers DROP CONSTRAINT taxpayers_one_per_document;
--;;
ALTER TABLE taxpayers ADD COLUMN environment text NOT NULL DEFAULT 'homologation'
  CHECK (environment IN ('homologation', 'production'));
--;;
ALTER TABLE taxpayers ALTER COLUMN environment DROP DEFAULT;
--;;
ALTER TABLE taxpayers ADD UNIQUE (api_client_id, document, environment);
