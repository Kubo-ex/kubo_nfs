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
│   ├── main.clj             # entrada: `api` ou `worker`
│   ├── system.clj           # Integrant
│   ├── domain/              # PURO
│   │   ├── dps/{build,validate,id}.clj
│   │   ├── issuance/state.clj
│   │   └── tax/             # tabelas e regras por vigência
│   ├── taxpayers/{commands,queries}/
│   ├── certificates/{commands,queries}/ + vault.clj
│   ├── issuance/{commands,queries}/
│   ├── capture/{commands,queries}/
│   ├── adapters/
│   │   ├── sefin.clj · adn.clj · mtls.clj · xml_store.clj
│   │   ├── object_store/{s3,sigv4}.clj   # cliente S3 próprio para o R2
│   │   └── xml/{sign,xsd,codec}.clj
│   ├── jobs/{queue,worker,schedule}.clj
│   ├── outbox/{publish,deliver}.clj
│   └── http/{routes,auth,api_v1,errors}.clj
├── test/{domain,integration,fixtures}/
└── docs/
```

Regras: `domain/` não faz I/O (nem lê o relógio); comandos são o único lugar que abre transação; adaptadores não contêm regra de negócio; `http/` só traduz contrato ↔ comandos/consultas.

## Fluxo de emissão

1. `POST /v1/issuances` com `Idempotency-Key` → `issuance/commands/receive.clj`:
   valida a entrada (malli), reserva o número da DPS (`dps_counters` com lock), grava `issuances` (status `received`), `issuance_events`, `outbox_events` e enfileira `sign_and_send` — **numa transação**. Responde `202` com o id.
2. Worker `sign_and_send`: decifra o A1 (auditoria em `certificate_usage`), monta a DPS (`domain/dps/build`), valida no XSD, assina (`adapters/xml/sign`), cifra e grava o XML no R2 (`xml_store`), envia à Sefin (gzip+base64 em JSON, mTLS 🟡) → status `sent`.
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

Transições permitidas ficam em `domain/issuance/state.clj`; qualquer outra lança erro.

## Fluxo de captura (2º marco)

Job recorrente por contribuinte com `can_query`: lê `capture_cursors.last_nsu`, pede ao ADN os documentos seguintes (`GET /DFe/{ultimoNSU}`, até 50 por vez), grava cada XML (`xml_store`) e `fiscal_documents` (deduplicação por `chave_acesso`), avança o cursor e publica `document.captured`. Lote cheio: continua. Nada novo (`ultNSU == maxNSU`): `next_allowed_at = now() + 1 h`. Primeira captura parte de `GET /DFe/PrimeiroNSU/{data}`. Ver [specs/captura-adn.md](specs/captura-adn.md).

## Segurança

- Chave de API guardada só como hash; comparação em tempo constante.
- Processo `api` sem a KEK; certificado em claro só na memória do worker (ADR-0007).
- Parser XML com DTD e entidades externas desabilitadas (proteção contra XXE).
- Logs sem certificado, senha, chave de API ou XML completo de contribuinte.
- XMLs cifrados no cliente (AES-256-GCM, DEK por objeto) antes de ir para o R2; `XML_KEK` em `api` e `worker`, separada da chave dos certificados (ADR-0009).
- Repositório público: `.gitignore` bloqueia `.pfx`, `.p12`, `.pem`, `.key`, `.env`; fixtures só anonimizadas.

## Operação

- Um servidor (VPS) com Postgres, `api` e `worker` (dois serviços systemd); XMLs cifrados no Cloudflare R2 (ADR-0009).
- Backup diário cifrado do banco fora do servidor; backup offline das chaves mestras (certificados e `XML_KEK`); teste de restauração mensal, incluindo ler XMLs do R2 a partir do backup.
- Health checks: `/health` (api) e heartbeat do worker no banco.
