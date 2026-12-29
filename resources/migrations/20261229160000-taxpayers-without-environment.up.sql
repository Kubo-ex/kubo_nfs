-- O ambiente passa a ser escolhido em cada emissão (ADR-0012). Falha, sem alterar nada, se o mesmo
-- documento estiver cadastrado nos dois ambientes: seria preciso decidir qual manter.
ALTER TABLE taxpayers DROP COLUMN environment;
--;;
ALTER TABLE taxpayers ADD CONSTRAINT taxpayers_one_per_document UNIQUE (api_client_id, document);
