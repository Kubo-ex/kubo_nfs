# ADR-0009: XMLs cifrados no Cloudflare R2

- **Status:** Accepted, alterado por [ADR-0010](0010-bloqueio-do-bucket-e-orfaos.md)
- **Data:** 2026-12-17
- **Substitui:** [ADR-0004](0004-xml-no-sistema-de-arquivos.md)

## Contexto
O ADR-0004 guardava os XMLs (DPS assinada, NFS-e autorizada, eventos, notas capturadas) no sistema de arquivos local. Isso amarra o serviço a um único servidor e exige backup próprio dos arquivos. O CEO decidiu usar o **Cloudflare R2** (armazenamento de objetos compatível com S3, sem cobrança de tráfego de saída).

É uma **exceção consciente** à diretriz de mínima dependência externa do produto Kubo (ADR-0010 do monorepo): o armazenamento é terceirizado, mas o código de acesso continua próprio e o serviço pode trocar de provedor S3-compatível sem mudar o domínio.

Os XMLs contêm dados pessoais e fiscais (CPF/CNPJ, valores, tomadores). 🟡 O R2 não oferece região na América do Sul, então os dados ficarão fora do Brasil, o que caracteriza transferência internacional pela LGPD.

## Opções
1. **R2 com a criptografia em repouso do próprio R2** — mais simples; o provedor tecnicamente consegue ler os XMLs.
2. **R2 com cifragem no cliente antes do upload** — o provedor só armazena dados ilegíveis; a chave passa a ser crítica para ler os XMLs.
3. **Manter o sistema de arquivos local (ADR-0004)** — descartado pelo CEO.

E para o acesso:
- **AWS SDK for Java v2** — pronto, mas com dezenas de dependências transitivas.
- **Cliente S3 próprio sobre `java.net.http`** — só as operações necessárias, com assinatura AWS SigV4.

## Decisão
R2 com **cifragem no cliente** e **cliente S3 próprio**.

**Cifragem**
- Cada XML é comprimido (gzip) e cifrado com **AES-256-GCM** usando uma chave de dados (DEK) aleatória por objeto.
- A DEK é cifrada pela **chave mestra de XML** (`XML_KEK`, com `key_id` versionado) e guardada em `fiscal_documents`, junto com o nonce. Nada que permita decifrar vai para o R2.
- A `XML_KEK` é **diferente** da chave mestra dos certificados (ADR-0007): os processos `api` (para servir `GET …/xml`) e `worker` têm a `XML_KEK`; só o `worker` tem a chave dos certificados.
- AAD do GCM inclui `taxpayer_id` e o `sha256` do XML original, impedindo trocar objetos entre registros.
- Backup offline obrigatório da `XML_KEK`: **sem ela os XMLs ficam ilegíveis**. Rotação por `key_id` com recifragem gradual (re-wrap da DEK basta; o objeto não precisa ser reenviado).

**Organização no bucket**
- Um bucket por ambiente (`kubo-nfse-homologation`, `kubo-nfse-production`).
- Chave do objeto: `xml/<aa>/<bb>/<sha256>.xml.gz.enc`, onde `sha256` é o hash do XML original. O mesmo XML recebido duas vezes vira um único objeto.
- Objetos são **imutáveis**: upload com `If-None-Match: *` (não sobrescreve, 412 se já existe) 🟢; bucket lock de 5 anos no prefixo `xml/` (ADR-0010).

**Ordem de gravação**
1. Cifra e faz o `PUT` no R2 (com checksum do conteúdo enviado).
2. Só depois faz o commit da linha em `fiscal_documents`.
Uma falha entre 1 e 2 deixa no máximo um objeto órfão, nunca uma linha sem objeto.

**Jobs de manutenção**
- ~~Limpeza de órfãos~~ → medição de órfãos, sem exclusão (ADR-0010).
- Verificação por amostragem: baixa, decifra e confere o `sha256`; divergência gera alerta.

**Cliente S3 próprio** (`adapters/object_store/`)
- Operações: `PUT` (condicional), `GET`, `HEAD`, `LIST` (paginado). ~~`DELETE`~~ removido pelo ADR-0010.
- Assinatura AWS SigV4 com `javax.crypto.Mac` (HMAC-SHA256), sobre `java.net.http.HttpClient`.
- Testes com os vetores de teste públicos da SigV4 e com um servidor S3 falso em memória na integração.
- Nenhuma dependência nova no `deps.edn`.

**Credenciais**
- Token de API do R2 restrito ao bucket do ambiente, com permissão de leitura e escrita de objetos; carregado como credencial do sistema (não no repositório nem no banco).

## Consequências
- ➕ O serviço deixa de depender do disco de um servidor; escalar `api` e `worker` em mais de uma máquina fica simples.
- ➕ A Cloudflare armazena só dados cifrados, o que reduz o risco da transferência internacional (LGPD). Ainda assim, registrar a base legal e as cláusulas do provedor na política de privacidade do Kubo.
- ➖ Dependência de um serviço externo e pago por armazenamento e operações (custo baixo no volume previsto 🔴 a estimar).
- ➖ A `XML_KEK` vira peça crítica: perdê-la torna ilegíveis todos os XMLs guardados. Backup offline e teste de restauração obrigatórios.
- ➖ 🟡 O R2 não tem versionamento de objetos; proteção contra exclusão por bucket lock (ADR-0010). Avaliar uma segunda cópia em outro provedor quando houver clientes em produção.
- O adaptador isolado permite trocar para outro provedor S3-compatível (inclusive MinIO self-hosted) sem mudar o domínio.

## A validar
- 🟢 Suporte do R2 a `If-None-Match: *` em `PUT` e a bucket lock ([specs/r2.md](../specs/r2.md)).
- 🟢 Ausência de região na América do Sul; jurisdições `eu` e `fedramp` (usar dica `enam`).
- 🔴 Custo mensal estimado no volume do piloto.
