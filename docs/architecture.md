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
                                            └── HTTPS (SigV4) ──► Cloudflare R2: xml/aa/bb/<hash>.xml.gz.enc (cifrado)
```

## Estrutura do repositório

```
kubo_nfse/
├── deps.edn · build.clj
├── resources/
│   ├── migrations/          # migratus (SQL)
│   ├── docs/                # OpenAPI e Scalar, servidos em /docs
│   ├── xsd/                 # leiautes oficiais versionados
│   └── config.edn           # configuração por ambiente (sem segredos)
├── src/kubo_nfse/
│   ├── main.clj             # entrada: `api`, `worker` ou `migrate`
│   ├── system.clj           # Integrant: componentes de cada processo
│   ├── config.clj           # configuração validada
│   ├── key_files.clj        # cria .env.api e .env.worker, com as chaves
│   ├── modules/
│   │   ├── issuance/        # emissão, cancelamento, substituição
│   │   ├── api_clients/     # clientes de API e autenticação
│   │   ├── documentation/   # OpenAPI e a página /docs (Scalar)
│   │   ├── taxpayers/       # contribuintes
│   │   ├── certificates/    # custódia do A1
│   │   ├── archive/         # envio dos XMLs ao R2 e conferência
│   │   ├── capture/         # captura no ADN
│   │   ├── events/          # feed e entrega de webhooks
│   │   ├── municipalities/  # lista de adesão ao emissor nacional
│   │   └── monitoring/      # /health e sinal de vida do worker
│   │       └── (cada módulo: domain/ commands/ queries/ db/ routes.clj jobs.clj)
│   ├── integrations/{sefin,adn}/
│   │   ├── archive/         # XMLs: cifra, guarda, envia ao R2 e abre (ADR-0009)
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
- **Registrar um evento:** `record!` só funciona dentro de uma transação e deve ser o último passo dela. Também agenda a entrega.
- **Entrega por webhook:** um job por evento, na fila `webhooks`, separada para que um cliente lento não atrase emissões. São 32 tentativas em cerca de 24 horas; depois o evento continua no feed. Pode chegar repetido ou fora de ordem.
- **Segredo do webhook:** cifrado com a chave pública de envio. A API o mostra uma vez e não consegue lê-lo; só o worker abre. Se essa chave for trocada, cada cliente precisa gerar outro segredo.
- **Endereço do webhook:** é escolhido pelo cliente, então o worker só conecta em IP público, no mesmo IP que conferiu, com HTTPS e sem seguir redirecionamento. `WEBHOOK_ALLOW_PRIVATE_NETWORK=true` libera a rede interna.

## Fluxo de emissão

1. **Pedido** (`request_issuance`, na api): `POST /v1/issuances` com `Idempotency-Key` e `Kubo-Environment`. Valida o formato, as regras fiscais e se há certificado que possa assinar; numa transação, reserva o número da DPS, grava a emissão (`received`) com uma cópia dos dados do contribuinte e agenda `sign_dps`. Responde `202`.
2. **Assinatura** (`sign_dps`, no worker): monta a DPS, confere no XSD, assina e guarda o XML → `signed`, e agenda `submit_dps`.
3. **Envio** (`submit_dps`, no worker): grava `sent` **antes** da chamada, envia e grava o resultado.

| Resposta da Sefin | Resultado |
|---|---|
| Nota gerada | `authorized`, XML guardado, evento `issuance.authorized` |
| Recusa com motivos | `rejected`, evento `issuance.rejected` |
| Certificado recusado ou ausente no primeiro envio | `failed`, evento `issuance.failed` |
| Sem resposta segura (timeout, 500, queda) | `retrying`: a fila tenta de novo |

**A nota nunca é duplicada nem abandonada:**
- Todo envio que não seja o primeiro consulta a Sefin pela DPS antes. Só reenvia se ela afirmar que não há nota.
- Uma nota encontrada só é aceita se tiver saído desta DPS. Se for de outro sistema que usou a mesma série e número, a emissão é recusada com `dps_number_taken`.
- Um resultado desconhecido **nunca vira `failed`**: seria dizer ao cliente que não há nota quando pode haver. A emissão fica em `retrying`; se as tentativas do job acabarem, `resume_issuances` agenda outro a cada 5 minutos.

**Idempotência:** a mesma chave com o mesmo pedido devolve a emissão existente; com um pedido diferente, `409`. A chave vale por cliente e ambiente.

**Numeração:** por documento, ambiente e série, porque é assim que a Sefin identifica a DPS. Dois clientes de API com a mesma empresa compartilham a sequência. A série padrão é 1; quem já emite por outro sistema deve enviar outra em `series`. Uma emissão recusada não devolve o número.

## Guarda dos XMLs

1. `archive/save!` comprime e cifra o XML e o grava em `archived_xmls`, na transação do resultado, e agenda `archive_xml`.
2. `archive_xml`, na fila `archive`, envia ao R2, lê de volta e só então apaga a cópia do banco. A fila é separada para um R2 lento não atrasar emissões.
3. `archive/open` lê do banco ou do R2, sem que o módulo precise saber onde está. R2 fora do ar: `503 archive_unavailable`.
4. A cada hora: retoma envios parados e confere os 20 XMLs há mais tempo sem leitura.

Sem R2 configurado, o passo 2 não roda e os XMLs ficam cifrados no banco (ADR-0009).

## Fluxo de cancelamento

1. **Pedido** (`request_cancellation`, na api): `POST /v1/issuances/{id}/cancel` com motivo e descrição. Só para nota `authorized`; vira `cancel-requested`. Repetir o pedido devolve a situação atual.
2. **Registro** (`cancel_nfse`, no worker): assina o evento `101101` e envia no ambiente em que a nota foi emitida.

| Resposta da Sefin | Emissão | Evento para o cliente |
|---|---|---|
| Registrado | `canceled`, XML do evento guardado | `issuance.canceled` |
| Recusado, e a consulta diz que a nota já está cancelada | `canceled` | `issuance.canceled` |
| Recusado, e não há cancelamento | volta a `authorized` | `issuance.cancellation_rejected` |
| Certificado recusado ou ausente no primeiro envio | volta a `authorized` | `issuance.cancellation_failed` |
| Sem resposta segura | continua `cancel-requested`; a fila tenta de novo | nenhum |

Reenviar um cancelamento é inofensivo, então aqui não é preciso consultar antes. A emissão só volta a `authorized` quando é certo que a nota não foi cancelada. O prazo e as regras do município ficam com a Sefin.

Substituição ainda não existe.

## Máquina de estados da emissão

```
received → signed → sent ──► authorized ──► cancel-requested ──► canceled
   │         │       │ ▲           │
   │         │       │ │           └──► substituted
   │         │       ├─┼──► rejected   (final)
   │         │       ▼ │
   │         │     retrying
   └─────────┴───────┴──► failed        (final: certamente não há nota)
```

Transições permitidas ficam em `modules/issuance/domain/state.clj`; qualquer outra lança erro.

## Fluxo de captura (2º marco)

Job recorrente por contribuinte com `can_query`: lê `capture_cursors.last_nsu`, pede ao ADN os documentos seguintes (`GET /DFe/{ultimoNSU}`, até 50 por vez), grava cada XML no R2 e `fiscal_documents` (deduplicação por `chave_acesso`), avança o cursor e publica `document.captured`. Lote cheio: continua. Nada novo (`ultNSU == maxNSU`): `next_allowed_at = now() + 1 h`. Primeira captura parte de `GET /DFe/PrimeiroNSU/{data}`. Ver [specs/captura-adn.md](specs/captura-adn.md).

## Segurança

- Chave de API com 256 bits aleatórios, guardada só como SHA-256 e buscada pelo hash: o tempo de resposta não revela nada sobre as chaves existentes. Clientes são criados, trocados e bloqueados em `/v1/clients`, só com a chave do administrador (`ADMIN_API_KEY`), que fica no ambiente da api. Uma chave não abre as rotas da outra.
- O ambiente vem do cabeçalho `Kubo-Environment` em cada emissão ou captura, sem padrão, e é gravado nela (ADR-0012).
- Env files separados por processo (`.env`, `.env.api`, `.env.worker`), carregados por `bin/with-env`, que os lê como dados e nunca os executa.
- `/docs` e `/openapi.json` são públicos e não contêm dados. O Scalar fica no repositório, com versão fixa, e a política de conteúdo (CSP) impede a página de carregar ou enviar algo para fora.
- Processo `api` sem a KEK, e se recusa a iniciar com ela; certificado em claro só na memória do worker (ADR-0007).
- Parser XML com DTD e entidades externas desabilitadas (proteção contra XXE).
- Logs sem certificado, senha, chave de API ou XML completo de contribuinte. Os dados de um `ex-info` aparecem no log: nunca coloque neles valores sensíveis fora de um `Secret`.
- XMLs cifrados no cliente (AES-256-GCM, DEK por objeto) antes de ir para o R2; `XML_KEKS` em `api` e `worker`, separada da chave dos certificados (ADR-0009).
- Repositório público: `.gitignore` bloqueia `.pfx`, `.p12`, `.pem`, `.key`, `.env`; fixtures só anonimizadas.

## Operação

- Um servidor (VPS) com Postgres, `api` e `worker` (dois serviços systemd); XMLs cifrados no Cloudflare R2 (ADR-0009).
- Backup diário cifrado do banco fora do servidor; backup offline das chaves mestras (certificados e XMLs); teste de restauração mensal, incluindo ler XMLs do R2 a partir do backup.
- Health checks: `/health` (api) e heartbeat do worker no banco.
