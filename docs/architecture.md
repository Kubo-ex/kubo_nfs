# Arquitetura — kubo_nfse

> Decisões em [`adr/`](adr/README.md). Confiança: 🟢 verificado · 🟡 provável · 🔴 a validar.

## Visão geral

```
   Cliente de API (Kubo, ERPs…)
        │  REST /v1 (Bearer)          ▲ webhooks HMAC + feed /v1/events
        ▼                              │
 ┌──────────────┐   jobs/outbox   ┌──────────────────────────┐
 │ processo api │ ──────────────► │ processo worker          │── mTLS ──► Sefin Nacional (emissão)
 │ (sem KEK)    │   PostgreSQL    │ (único com a KEK do A1)  │── mTLS ──► ADN (distribuição/captura)
 └──────────────┘ ◄────────────── └──────────────────────────┘
        │                                   │
        └──────── PostgreSQL ───────────────┤
                                            └── HTTPS (SigV4) ──► Cloudflare R2: xml/aa/bb/<sha256>.xml.gz.enc (cifrado)
```

## Estrutura do repositório

```
kubo_nfse/
├── deps.edn · build.clj
├── resources/
│   ├── migrations/          # migratus (SQL)
│   ├── xsd/                 # leiautes oficiais versionados
│   └── config.edn           # configuração por ambiente (sem segredos)
├── src/kubo_nfse/
│   ├── main.clj             # entrada: `api`, `worker` ou `migrate`
│   ├── system.clj           # Integrant: componentes de cada processo
│   ├── cli.clj              # comandos de operação: migrações e clientes de API
│   ├── config.clj           # configuração validada
│   ├── key_files.clj        # cria .env.api e .env.worker
│   ├── modules/
│   │   ├── issuance/        # emissão, cancelamento, substituição
│   │   ├── api_clients/     # clientes de API e autenticação
│   │   ├── taxpayers/       # contribuintes
│   │   ├── certificates/    # custódia do A1
│   │   ├── capture/         # captura no ADN
│   │   ├── events/          # feed e entrega de webhooks
│   │   └── monitoring/      # /health e sinal de vida do worker
│   │       └── (cada módulo: domain/ commands/ queries/ db/ routes.clj jobs.clj)
│   ├── integrations/{sefin,adn,r2}/
│   │   └── vault/           # cofre dos certificados: único que os abre (ADR-0007)
│   ├── shared/              # regras puras usadas por mais de um módulo (CPF/CNPJ, campos)
│   └── platform/{db,queue,outbox,http,crypto,xml}/ · scheduler.clj · secret.clj
├── test/{unit,integration,fixtures}/   # espelham src/
└── docs/
```

Regras, dependências permitidas e o contrato de comandos e consultas: [ADR-0011](adr/0011-modulos-e-cqrs-leve.md). Em resumo: `domain/` é puro; comandos mudam estado e consultas só leem; nenhuma chamada externa com transação aberta; o teste de arquitetura verifica as camadas.

## Fila de jobs e eventos

Implementação do [ADR-0005](adr/0005-fila-e-outbox-no-postgres.md), em `platform/queue/` e `platform/outbox/`.

- **Criar um job:** `enqueue!` com a conexão da transação do comando. `:unique-key` impede dois jobs iguais pendentes ou em execução.
- **Tratar um job:** cada módulo declara os seus em `jobs.clj`, e `system.clj` os reúne. O tratador devolve `{:ok …}`, `{:error …}` (tenta de novo) ou `{:error {:permanent? true …}}` (encerra).
- **Entrega "pelo menos uma vez":** um job pode rodar de novo se o worker cair antes de gravar o resultado. Todo tratador precisa ser seguro se repetido.
- **Novas tentativas:** 5 s, 10 s, 20 s… até 1 h, com variação aleatória de até 20% e 20 tentativas por padrão.
- **Worker que caiu:** depois de `WORKER_LOCK_TIMEOUT_MS` (10 min) o job volta para a fila. Nenhum job pode durar mais que isso; toda chamada externa precisa de timeout.
- **Registrar um evento:** `record!` só funciona dentro de uma transação e deve ser o último passo dela.

## Fluxo de emissão

1. `POST /v1/issuances` com `Idempotency-Key` e `Kubo-Environment` → `issuance/commands/request_issuance.clj`:
   valida a entrada (malli), reserva o número da DPS (`dps_counters` com lock), grava `issuances` (status `received`), `issuance_events`, `outbox_events` e enfileira `send_dps` — **numa transação**. Responde `202` com o id.
2. Worker, `issuance/commands/send_dps.clj`, em passos separados e sem transação aberta durante chamadas externas:
   1. decifra o A1 (auditoria em `certificate_usage`), monta a DPS (`domain/build_dps`), valida no XSD, assina (`platform/xml`), cifra e grava o XML no R2 → transação: `signed`;
   2. transação: `sent` (intenção de envio registrada **antes** da chamada);
   3. envia à Sefin (gzip+base64 em JSON, mTLS 🟡);
   4. transação: grava o resultado. Um job que recomeça em `sent` consulta a DPS antes de reenviar.
3. Resposta da Sefin:
   - autorizada → guarda o XML da NFS-e, `chave_acesso`, `numero_nfse` → `authorized` + evento `issuance.authorized`;
   - rejeitada → `rejected` com códigos e mensagens + `issuance.rejected`;
   - falha de rede/timeout → **consulta a DPS antes de reenviar** (`HEAD /dps/{id}`; se existir, `GET /dps/{id}` devolve a chave) (nunca duplicar) → retry com espera exponencial; após o limite → `failed`.
4. Cancelamento: `POST /v1/issuances/{id}/cancel` → job envia o evento de cancelamento assinado 🟡 → `canceled`.
5. Substituição: nova emissão que referencia a nota substituída 🟡 → a original vira `substituted`.

## Máquina de estados da emissão

```
received → signed → sent ──► authorized ──► cancel_requested ──► canceled
                      │           │
                      │           └──► substituted
                      ├──► rejected            (final)
                      └──► retrying ──► sent | failed (final)
```

Transições permitidas ficam em `modules/issuance/domain/state.clj`; qualquer outra lança erro.

## Fluxo de captura (2º marco)

Job recorrente por contribuinte com `can_query`: lê `capture_cursors.last_nsu`, pede ao ADN os documentos seguintes (`GET /DFe/{ultimoNSU}`, até 50 por vez), grava cada XML no R2 e `fiscal_documents` (deduplicação por `chave_acesso`), avança o cursor e publica `document.captured`. Lote cheio: continua. Nada novo (`ultNSU == maxNSU`): `next_allowed_at = now() + 1 h`. Primeira captura parte de `GET /DFe/PrimeiroNSU/{data}`. Ver [specs/captura-adn.md](specs/captura-adn.md).

## Segurança

- Chave de API com 256 bits aleatórios, guardada só como SHA-256 e buscada pelo hash: o tempo de resposta não revela nada sobre as chaves existentes. Só quem administra o servidor cria, troca ou bloqueia chaves (`cli.clj`).
- O ambiente vem do cabeçalho `Kubo-Environment` em cada emissão ou captura, sem padrão, e é gravado nela (ADR-0012).
- Env files separados por processo (`.env`, `.env.api`, `.env.worker`), carregados por `bin/with-env`, que os lê como dados e nunca os executa.
- Processo `api` sem a KEK, e se recusa a iniciar com ela; certificado em claro só na memória do worker (ADR-0007).
- Parser XML com DTD e entidades externas desabilitadas (proteção contra XXE).
- Logs sem certificado, senha, chave de API ou XML completo de contribuinte. Os dados de um `ex-info` aparecem no log: nunca coloque neles valores sensíveis fora de um `Secret`.
- XMLs cifrados no cliente (AES-256-GCM, DEK por objeto) antes de ir para o R2; `XML_KEK` em `api` e `worker`, separada da chave dos certificados (ADR-0009).
- Repositório público: `.gitignore` bloqueia `.pfx`, `.p12`, `.pem`, `.key`, `.env`; fixtures só anonimizadas.

## Operação

- Um servidor (VPS) com Postgres, `api` e `worker` (dois serviços systemd); XMLs cifrados no Cloudflare R2 (ADR-0009).
- Backup diário cifrado do banco fora do servidor; backup offline das chaves mestras (certificados e `XML_KEK`); teste de restauração mensal, incluindo ler XMLs do R2 a partir do backup.
- Health checks: `/health` (api) e heartbeat do worker no banco.
