# ADR-0003: Modelo de dados genérico — clientes de API → contribuintes

- **Status:** Accepted, alterado por [ADR-0012](0012-ambiente-por-requisicao.md): o contribuinte não é mais separado por ambiente
- **Data:** 2026-12-17

## Contexto
O `kubo_nfse` é open source: além do Kubo, outros sistemas (ERPs, softwares contábeis) poderão usá-lo. O modelo não pode depender de conceitos do Kubo (escritório, empresa do Kubo).

## Decisão
- **`api_clients`**: quem chama o serviço (o Kubo é o primeiro). Autentica por chave de API (guardada só como hash) e recebe webhooks.
- **`taxpayers`**: contribuintes (CPF/CNPJ) de um cliente de API, separados por ambiente (homologação/produção).
- Abaixo do contribuinte: `certificates`, `dps_counters`, `issuances` (+ `issuance_events`), `capture_cursors`, `fiscal_documents`.
- Infra: `jobs`, `outbox_events`, `certificate_usage` (auditoria), `municipalities` (referência).

Regras invariantes, garantidas por restrições no banco sempre que possível:
- a mesma `idempotency_key` de um cliente nunca gera duas emissões (`UNIQUE`);
- o número da DPS por contribuinte e série nunca se repete (`UNIQUE` + contador com lock de linha);
- tabelas de auditoria e de eventos são **só inserção** (sem `UPDATE`/`DELETE` pelo papel da aplicação);
- todo dado de contribuinte carrega `taxpayer_id`, e toda consulta filtra pelo `api_client_id` autenticado.

Detalhamento completo em [`../data-model.md`](../data-model.md).

## Consequências
- ➕ Útil para qualquer integrador, não só para o Kubo.
- ➖ O Kubo precisa mapear "empresa" → `taxpayer` do seu lado.
- Isolamento por cliente de API é feito na aplicação; avaliar Row-Level Security quando houver clientes externos em produção.
