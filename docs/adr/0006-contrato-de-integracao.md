# ADR-0006: Contrato de integração — REST `/v1`, webhooks HMAC e feed de eventos

- **Status:** Accepted, alterado por [ADR-0012](0012-ambiente-por-requisicao.md): cabeçalho `Kubo-Environment` em emissão e captura
- **Data:** 2026-12-17

## Contexto
O Kubo e outros integradores precisam pedir emissões e capturas e ser avisados de resultados. O contrato precisa ser estável, versionado e simples de usar por qualquer linguagem.

## Decisão
**API REST JSON, versionada no caminho (`/v1`)**, autenticada por chave de API no cabeçalho `Authorization: Bearer`.

Todo o uso do serviço é pela API. No servidor ficam só a instalação e as migrações.

Recursos iniciais:
- `POST /v1/clients`, `GET /v1/clients`, `POST /v1/clients/{id}/rotate-key`, `DELETE /v1/clients/{id}` (acrescentado em 2026-12-29: antes eram comandos no servidor; exigem a chave do administrador)
- `POST /v1/taxpayers`, `GET /v1/taxpayers/{id}`, `PATCH /v1/taxpayers/{id}` (acrescentado em 2026-12-29: regime, município, inscrição e razão social mudam; documento não)
- `POST /v1/taxpayers/{id}/certificates` (upload do A1; `202`, conferido depois pelo worker; a resposta nunca devolve o certificado), `GET …/certificates/{cid}` (situação), `DELETE …/certificates/{cid}` (revogação)
- `POST /v1/issuances` (exige cabeçalho `Idempotency-Key`), `GET /v1/issuances/{id}`, `POST /v1/issuances/{id}/cancel`, `POST /v1/issuances/{id}/substitute`
- `GET /v1/issuances/{id}/xml`, `GET /v1/issuances/{id}/cancellation/xml`, `GET /v1/documents/{id}/xml`
- `POST /v1/taxpayers/{id}/capture` (dispara captura), `GET /v1/documents?taxpayer_id=…&since=…`
- `GET /v1/events?after=<cursor>` (feed)
- `GET /v1/municipalities`, `PUT`, `DELETE /v1/municipalities/{code}` (acrescentado em 2026-12-29: adesão ao emissor nacional, preenchida à mão com a chave do administrador; só orienta)
- `PUT`, `GET`, `DELETE /v1/webhook`, `POST /v1/webhook/rotate-secret`, `POST /v1/webhook/test` (acrescentado em 2026-12-29: um webhook por cliente)

**Eventos** (`issuance.authorized`, `issuance.rejected`, `issuance.failed`, `issuance.canceled`, `issuance.cancellation_rejected`, `issuance.cancellation_failed`, `issuance.substituted`, `document.captured`, `certificate.activated`, `certificate.rejected`, `certificate.expiring`, `webhook.test`):
- Entregues por **webhook**: `POST` na URL do cliente, corpo JSON, cabeçalhos `Kubo-Event-Id`, `Kubo-Timestamp` e `Kubo-Signature` (HMAC-SHA256 de `timestamp.corpo` com o segredo do cliente).
- Retry com espera exponencial por até 24 h; o cliente deve tratar eventos de forma idempotente pelo `Kubo-Event-Id`.
- **Feed `/v1/events`** com cursor para recuperar qualquer evento perdido.

**Versionamento:** campos novos podem ser adicionados em `/v1`; remover ou mudar significado exige `/v2`. Especificação em OpenAPI dentro do repositório, mostrada em `/docs` com Scalar (2026-12-29).

## Consequências
- ➕ Qualquer integrador consegue usar com HTTP e um verificador de HMAC.
- ➕ Webhook perdido não perde informação (feed).
- ➖ Clientes precisam expor uma URL HTTPS para webhooks ou usar só o feed.
