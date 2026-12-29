# Architecture Decision Records — kubo_nfse

Formato: Contexto → Opções → Decisão → Consequências. Um ADR pode ser substituído (`Superseded by ADR-XXXX`), nunca apagado.
Confiança das afirmações: 🟢 verificado · 🟡 provável · 🔴 suposição a validar.

| # | Título | Status | Data |
|---|---|---|---|
| [0001](0001-stack-clojure-jdk.md) | Stack: Clojure sobre o JDK 25, com o mínimo de dependências | Accepted | 2026-12-17 |
| [0002](0002-organizacao-do-codigo.md) | Organização do código: domínio puro, comandos e consultas por arquivo | Superseded by 0011 | 2026-12-17 |
| [0003](0003-modelo-de-dados.md) | Modelo de dados genérico: clientes de API → contribuintes | Accepted, alterado por 0012 | 2026-12-17 |
| [0004](0004-xml-no-sistema-de-arquivos.md) | XMLs no sistema de arquivos, endereçados por conteúdo | Superseded by 0009 | 2026-12-17 |
| [0005](0005-fila-e-outbox-no-postgres.md) | Fila de jobs e outbox no próprio Postgres | Accepted | 2026-12-17 |
| [0006](0006-contrato-de-integracao.md) | Contrato de integração: REST `/v1`, webhooks HMAC e feed de eventos | Accepted, alterado por 0012 | 2026-12-17 |
| [0007](0007-custodia-do-certificado-a1.md) | Custódia do certificado A1 | Accepted | 2026-12-17 |
| [0008](0008-primeiro-marco-emissao-homologacao.md) | 1º marco: emissão em homologação | Accepted | 2026-12-17 |
| [0009](0009-xml-cifrado-no-cloudflare-r2.md) | XMLs cifrados no Cloudflare R2 | Accepted, alterado por 0010 | 2026-12-17 |
| [0010](0010-bloqueio-do-bucket-e-orfaos.md) | Bloqueio do bucket no R2 e objetos órfãos aceitos | Accepted | 2026-12-17 |
| [0011](0011-modulos-e-cqrs-leve.md) | Módulos por assunto, CQRS leve e um caso de uso por arquivo | Accepted | 2026-12-29 |
| [0012](0012-ambiente-por-requisicao.md) | Ambiente escolhido em cada requisição | Accepted | 2026-12-29 |

Documentos relacionados: [arquitetura](../architecture.md) · [modelo de dados](../data-model.md) · [roadmap](../roadmap.md).
