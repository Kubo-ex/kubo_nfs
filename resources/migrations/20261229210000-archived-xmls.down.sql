DO $$ BEGIN
  IF EXISTS (SELECT FROM archived_xmls) THEN
    RAISE EXCEPTION 'desfazer esta migração perderia os XMLs guardados';
  END IF;
END $$;
--;;
ALTER TABLE issuance_documents
  DROP COLUMN xml_id,
  ADD COLUMN xml bytea NOT NULL;
--;;
DROP TABLE archived_xmls;
