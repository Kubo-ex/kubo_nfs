# ADR-0004: XMLs no sistema de arquivos, endereçados por conteúdo

- **Status:** Superseded by [ADR-0009](0009-xml-cifrado-no-cloudflare-r2.md)
- **Data:** 2026-12-17

## Contexto
Precisamos guardar, sem alteração, todo XML relevante: DPS assinada, NFS-e autorizada, eventos (cancelamento etc.) e notas capturadas no ADN. São documentos fiscais com valor legal; perder ou alterar um é grave.

## Opções
1. **Postgres `bytea` com gzip** — tudo num banco, uma transação e um backup.
2. **Sistema de arquivos local** — banco guarda só metadados e hash; banco menor.
3. **MinIO self-hosted** — armazenamento de objetos; mais um serviço para operar.

## Decisão
Opção 2, com endereçamento por conteúdo.

- Caminho: `<XML_ROOT>/<aa>/<bb>/<sha256>.xml.gz`, onde `aa` e `bb` são os 4 primeiros caracteres do hash SHA-256 do XML **original** (antes do gzip).
- O banco (`fiscal_documents`) guarda `sha256`, tamanho e metadados; nunca o caminho absoluto.
- **Imutável:** um arquivo nunca é sobrescrito nem editado. O mesmo XML recebido duas vezes vira um único arquivo.
- **Ordem de gravação:**
  1. grava em `<XML_ROOT>/tmp/` e chama `fsync`;
  2. move (`rename` atômico) para o caminho final e faz `fsync` do diretório;
  3. só então faz o commit da linha no banco.
  Uma queda no meio deixa no máximo um arquivo órfão, nunca uma linha sem arquivo.
- **Job de verificação:** remove órfãos com mais de 24 h em `tmp/` e sem referência; compara periodicamente o hash de cada arquivo com o banco e alerta divergências.
- **Backup:** banco e `<XML_ROOT>` no mesmo procedimento e no mesmo teste mensal de restauração.
- Acesso aos arquivos só via um adaptador (`adapters/xml_store.clj`), para permitir trocar o armazenamento depois.

## Consequências
- ➕ Banco pequeno e rápido; arquivos fáceis de inspecionar e copiar.
- ➖ Consistência entre banco e disco depende do protocolo acima e do job de verificação.
- ➖ Escalar para mais de um servidor exigirá armazenamento compartilhado (ou MinIO); o adaptador isola essa troca.
