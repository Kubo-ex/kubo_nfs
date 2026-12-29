# ADR-0009: XMLs cifrados no Cloudflare R2

- **Status:** Accepted, alterado por [ADR-0010](0010-bloqueio-do-bucket-e-orfaos.md)
- **Data:** 2026-12-17, revisto em 2026-12-29 (ordem de gravação, nome do objeto e jobs)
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
- A DEK é cifrada pela **chave mestra de XML** (`XML_KEKS`, com `key_id` versionado) e guardada em `archived_xmls`, no banco. Nada que permita decifrar vai para o R2.
- A chave de XML é **diferente** da chave mestra dos certificados (ADR-0007): os processos `api` (para servir `GET …/xml`) e `worker` a têm; só o `worker` tem a chave dos certificados.
- AAD do GCM inclui o id do registro, o `taxpayer_id`, o SHA-256 do XML original e o `key_id`, impedindo trocar conteúdos entre registros.
- Backup offline obrigatório da chave de XML **e backup do banco, que tem as DEKs: sem qualquer um dos dois os XMLs ficam ilegíveis**. Rotação por `key_id` com recifragem gradual (re-wrap da DEK basta; o objeto não precisa ser reenviado).

**Organização no bucket**
- Um bucket por ambiente (`kubo-nfse-homologation`, `kubo-nfse-production`).
- Chave do objeto: `xml/<aa>/<bb>/<hash>.xml.gz.enc`, onde `hash` é o SHA-256 do **conteúdo cifrado**. O mesmo nome tem sempre o mesmo conteúdo, então repetir um envio é seguro. (Com o hash do XML original, como previsto antes, o mesmo XML guardado por duas empresas teria o mesmo nome e DEKs diferentes: a segunda não abriria. O nome também revelaria à Cloudflare quem tem um XML conhecido.)
- Objetos são **imutáveis**: upload com `If-None-Match: *` (não sobrescreve, 412 se já existe) 🟢; bucket lock de 5 anos no prefixo `xml/` (ADR-0010).

**Ordem de gravação**
1. O XML é gravado **cifrado no banco**, em `archived_xmls`, na mesma transação do resultado da emissão.
2. Um job do worker, em fila própria, faz o `PUT` no R2 e **lê o objeto de volta**.
3. Só se o conteúdo lido for idêntico, a cópia do banco é apagada.

- Se o R2 cair, as emissões continuam: os XMLs esperam no banco, legíveis pela API, e o envio é retomado.
- A DPS só é enviada ao R2 24 h depois, porque uma nova tentativa na Sefin precisa dela.
- **O R2 é opcional.** Sem configuração, os XMLs ficam cifrados no banco; ao configurá-lo, os que esperavam são enviados.
- Antes, o `PUT` vinha primeiro. Isso exigiria o R2 no ar para gravar uma nota já autorizada, ou uma chamada externa no meio da transação.

**Jobs de manutenção**
- ~~Limpeza~~ ~~e medição de órfãos~~: desnecessária, porque o registro existe no banco antes do objeto. Só a restauração de um backup antigo do banco deixaria objetos sem registro.
- Retomada, de hora em hora, dos envios cujo job acabou sem sucesso.
- Verificação: a cada hora, baixa e abre os 20 XMLs há mais tempo sem conferência; problema vira erro no log, repetido até ser resolvido.

**Cliente S3 próprio** (`integrations/archive/`)
- Operações: `PUT` (condicional) e `GET`. ~~`DELETE`~~ removido pelo ADR-0010; ~~`HEAD`~~ e ~~`LIST`~~ não foram necessários.
- Assinatura AWS SigV4 com `javax.crypto.Mac` (HMAC-SHA256), sobre `java.net.http.HttpClient`.
- Testes com os vetores de teste públicos da SigV4 e com um servidor S3 falso em memória na integração.
- Nenhuma dependência nova no `deps.edn`.

**Credenciais**
- Tokens de API do R2 restritos aos dois buckets: só leitura na `api`, leitura e escrita no `worker`. Ficam nos env files de cada processo, nunca no repositório nem no banco.

## Consequências
- ➕ O serviço deixa de depender do disco de um servidor; escalar `api` e `worker` em mais de uma máquina fica simples.
- ➕ A Cloudflare armazena só dados cifrados, o que reduz o risco da transferência internacional (LGPD). Ainda assim, registrar a base legal e as cláusulas do provedor na política de privacidade do Kubo.
- ➖ Dependência de um serviço externo e pago por armazenamento e operações (custo baixo no volume previsto 🔴 a estimar).
- ➖ A chave de XML vira peça crítica: perdê-la torna ilegíveis todos os XMLs guardados. Backup offline e teste de restauração obrigatórios.
- ➖ 🟡 O R2 não tem versionamento de objetos; proteção contra exclusão por bucket lock (ADR-0010). Avaliar uma segunda cópia em outro provedor quando houver clientes em produção.
- O adaptador isolado permite trocar para outro provedor S3-compatível (inclusive MinIO self-hosted) sem mudar o domínio.

## A validar
- 🟢 Suporte do R2 a `If-None-Match: *` em `PUT` e a bucket lock ([specs/r2.md](../specs/r2.md)).
- 🟢 Ausência de região na América do Sul; jurisdições `eu` e `fedramp` (usar dica `enam`).
- 🔴 Custo mensal estimado no volume do piloto.
