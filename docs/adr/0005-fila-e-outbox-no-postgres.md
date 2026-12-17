# ADR-0005: Fila de jobs e outbox no próprio Postgres

- **Status:** Accepted
- **Data:** 2026-12-17

## Contexto
Assinar e enviar DPS, consultar status, capturar no ADN por NSU e entregar webhooks são trabalhos assíncronos, com novas tentativas e agendamento. A diretriz é não adicionar infraestrutura (Redis, RabbitMQ).

## Opções
1. **Fila própria no Postgres** — tabela `jobs` com `SELECT … FOR UPDATE SKIP LOCKED`.
2. **Biblioteca de fila sobre Postgres** — menos código nosso, mais uma dependência.
3. **Broker externo** — descartado pela diretriz.

## Decisão
Opção 1.

**Fila (`jobs`)**
- Worker busca lotes com `FOR UPDATE SKIP LOCKED` filtrando `state = 'available' AND run_at <= now()`.
- Retry com espera exponencial e limite de tentativas por tipo de job; depois do limite, `state = 'dead'` com o último erro.
- Jobs travados por um worker que morreu voltam à fila após tempo limite (`locked_at` antigo).
- Chave de unicidade opcional (`unique_key`) para impedir jobs duplicados (ex.: um único job de captura por contribuinte).
- Jobs recorrentes (captura periódica, verificação de XML) agendados pelo próprio worker.

**Outbox (`outbox_events`)**
- Toda mudança de estado relevante grava, **na mesma transação**, a linha em `issuance_events` e o evento em `outbox_events`.
- Um job entrega os eventos via webhook (ADR-0006) com retry; o feed `/v1/events` lê da mesma tabela.

**Regra de ouro:** nenhum job chama a Sefin duas vezes para a mesma DPS sem antes consultar o status dela (envio idempotente).

## Consequências
- ➕ Zero infraestrutura extra; jobs e dados na mesma transação.
- ➖ Volume muito alto exigiria particionamento ou um broker; não é o caso no horizonte do MVP.
