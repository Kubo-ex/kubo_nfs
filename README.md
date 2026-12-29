# kubo_nfse

Motor open source de NFS-e no **padrão nacional**. Você envia um pedido em JSON; ele monta, assina e envia a nota à Sefin Nacional, e guarda o resultado. Todo o uso é pela API REST. Já aceita os grupos de IBS/CBS da reforma tributária.

**Índice:** [Situação](#situação) · [Mapa do caminho](#mapa-do-caminho) · [Arquitetura](#arquitetura) · [Passo a passo](#passo-a-passo-do-zero-à-primeira-nota) · [Receber avisos](#receber-avisos) · [Lista de municípios](#lista-de-municípios) · [Documentação da API](#documentação-da-api) · [Se algo der errado](#se-algo-der-errado) · [Referência](#referência) · [Desenvolvimento](#desenvolvimento)

## Situação

> Em desenvolvimento. O ciclo de emissão funciona contra uma Sefin simulada nos testes, mas **ainda não foi provado contra a Sefin real**. Não use em produção.

| Função | Situação |
|---|---|
| Cadastro de contribuintes e custódia do certificado A1 | ✅ |
| Emitir, consultar, baixar o XML e cancelar | ✅ com a Sefin simulada |
| XMLs cifrados, no banco ou no Cloudflare R2 | ✅ com o R2 simulado |
| Webhooks e feed de eventos | ✅ |
| Documentação interativa da API | ✅ |
| Captura das notas de serviços tomados | a fazer |
| Substituição e DANFSe (PDF) | a fazer |

O plano completo está no [roadmap](docs/roadmap.md). Fora do escopo: sistemas próprios de prefeituras, fora do padrão nacional.

## Mapa do caminho

```mermaid
mindmap
  root((Primeira nota))
    1 Preparar
      JDK 25 e Clojure
      Docker
      curl e jq
      Certificado A1
    2 Instalar
      make env
      make up
      make migrate
    3 Ligar
      make api
      make worker
    4 Cadastrar
      Cliente de API
      Contribuinte
      Certificado
    5 Emitir
      Escolher homologação
      Enviar o pedido
      Consultar a situação
      Baixar o XML
    6 Cancelar
      Informar o motivo
      Consultar a situação
```

A ordem importa: cada etapa usa o que a anterior criou.

```mermaid
flowchart TD
  A["Passo 1: instalar<br/>make env, make up, make migrate"] --> B["Passo 2: ligar<br/>make api, make worker"]
  B --> C["Passo 3: criar o cliente<br/>com a chave do administrador"]
  C --> D["Passo 4: cadastrar a empresa<br/>gera o TAXPAYER_ID"]
  D --> E["Passo 5: enviar o certificado A1"]
  E --> F{"Certificado ativo?"}
  F -- não --> E
  F -- sim --> G["Passo 6: emitir em homologação<br/>gera o ISSUANCE_ID"]
  G --> H{"Situação da emissão"}
  H -- authorized --> I["Passo 7: baixar o XML"]
  H -- "rejected ou failed" --> J["Corrigir e emitir<br/>com outra Idempotency-Key"]
  J --> G
  I --> K["Passo 8: cancelar, se precisar"]
```

## Arquitetura

São dois processos e um banco. A **API** recebe os pedidos e responde na hora. O **worker** faz o trabalho demorado, e é o único que consegue abrir os certificados.

```mermaid
flowchart LR
  C["Seu sistema"] -- "REST /v1" --> A["API<br/>sem a chave dos certificados"]
  A -- "pedidos e fila" --> P[("PostgreSQL")]
  P -- "tarefas" --> W["Worker<br/>abre o certificado e assina"]
  W -- "resultados" --> P
  W -- "TLS com o certificado A1" --> S["Sefin Nacional"]
  W -- "webhook assinado" --> C
  W -- "XMLs cifrados" --> R[("Cloudflare R2<br/>opcional")]
  R -- "XMLs cifrados" --> A
```

### O que acontece em uma emissão

```mermaid
sequenceDiagram
  participant C as Seu sistema
  participant A as API
  participant P as PostgreSQL
  participant W as Worker
  participant S as Sefin
  C->>A: POST /v1/issuances
  A->>A: valida o pedido
  A->>P: reserva o número e agenda
  A-->>C: 202 com o id
  P->>W: tarefa
  W->>W: monta a DPS, confere e assina
  W->>S: envia
  S-->>W: nota ou recusa
  W->>P: grava o resultado e o XML
  C->>A: GET /v1/issuances/id
  A-->>C: situação
```

**DPS** é a declaração que nós enviamos; **NFS-e** é a nota que a Sefin devolve.

### Garantias
- **Não duplica:** repetir o pedido com a mesma `Idempotency-Key` devolve a mesma emissão. Sem resposta da Sefin, o worker consulta antes de reenviar.
- **Não dá falso "falhou":** enquanto a nota puder existir, a emissão fica em `retrying` e o worker continua tentando.
- **Protege o certificado:** ele é guardado cifrado, e a chave mestra fica só no worker.
- **Protege os XMLs:** são cifrados antes de ir para o banco ou para o R2, e o banco só apaga a cópia dele depois de ler o R2 e conferir.

### Organização do código

| Pasta | Conteúdo |
|---|---|
| `src/kubo_nfse/modules/` | um módulo por assunto, cada um com `domain/` (regras), `commands/` (mudam o estado) e `queries/` (só leem) |
| `src/kubo_nfse/integrations/` | Sefin, cofre de certificados, guarda dos XMLs e entrega de webhooks |
| `src/kubo_nfse/platform/` | banco, fila, HTTP, criptografia e XML |
| `resources/` | configuração, migrações e leiautes oficiais (XSD) |
| `docs/` | arquitetura, decisões e especificações |

Detalhes: [arquitetura](docs/architecture.md) · [modelo de dados](docs/data-model.md) · [decisões (ADRs)](docs/adr/README.md) · [especificações da NFS-e](docs/specs/README.md).

## Passo a passo: do zero à primeira nota

### Antes de começar
- JDK 25, [Clojure CLI](https://clojure.org/guides/install_clojure), Docker, `make`, `curl` e `jq`.
- O **certificado A1** (`.pfx` ou `.p12`) da empresa que vai emitir, e a senha. A matriz serve para as filiais.
- Um município que emita pelo sistema nacional. Veja no [painel da Receita](https://www.gov.br/nfse/pt-br/municipios/monitoramento-adesoes) e confirme com a prefeitura.

Sem certificado, você consegue ir até o passo 4. O ciclo completo, com certificado fictício e Sefin simulada, roda com `make test`.

> **O worker fala com a Sefin de verdade**, mesmo no seu computador. Com `production`, a nota tem valor fiscal. Este guia usa `homologation`.

### Passo 1: instalar

```bash
git clone https://github.com/Kubo-ex/kubo_nfs.git
cd kubo_nfs
make env        # cria os env files, com chaves novas
make up         # sobe o PostgreSQL local
make migrate    # cria as tabelas
```

**Guarde uma cópia de `.env.worker` em lugar seguro, fora deste computador.** Sem as chaves mestras que estão nele, os certificados e os XMLs guardados não abrem mais.

### Passo 2: ligar

Deixe cada processo rodando em um terminal:

```bash
make api
```

```bash
make worker
```

Em um terceiro terminal, na mesma pasta, confira a API. Os próximos passos também são nele:

```bash
curl http://127.0.0.1:8080/health      # {"status":"ok"}
```

### Passo 3: criar o cliente de API

O cliente é o sistema que vai chamar a API. Quem cria clientes é o administrador, com a chave que o `make env` gerou em `.env.api`:

```bash
ADMIN_API_KEY=$(sed -n 's/^ADMIN_API_KEY=//p' .env.api)

API_KEY=$(curl -s http://127.0.0.1:8080/v1/clients \
  -H "Authorization: Bearer $ADMIN_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"name": "Meu sistema"}' | jq -r .api_key)
```

A chave do cliente aparece **só nessa resposta**. Aqui ela fica na variável `API_KEY`; no seu sistema, guarde-a como segredo. Se perder, gere outra em `POST /v1/clients/{id}/rotate-key`.

### Passo 4: cadastrar a empresa

Troque os dados pelos da sua empresa:

```bash
TAXPAYER_ID=$(curl -s http://127.0.0.1:8080/v1/taxpayers \
  -H "Authorization: Bearer $API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "document": "11222333000181",
    "legal_name": "Minha Empresa Ltda",
    "municipality_code": "3550308",
    "simples_nacional": "not_opted"
  }' | tee /dev/stderr | jq -r .id)
```

| Campo | Valor |
|---|---|
| `document` | CNPJ ou CPF, igual ao do certificado |
| `municipality_code` | código IBGE da cidade, com 7 dígitos |
| `simples_nacional` | `not_opted` (não optante), `me_epp` ou `mei` |
| `municipal_registration` | inscrição municipal, se houver |
| `special_tax_regime` | regime especial de ISS; o padrão é `none` |

### Passo 5: enviar o certificado

Digite a senha do certificado. Ela não aparece na tela nem fica no histórico:

```bash
read -rs PFX_PASSWORD && export PFX_PASSWORD
```

O arquivo vai em base64, dentro do JSON:

```bash
CERTIFICATE_ID=$(base64 < ~/empresa.pfx | tr -d '\n' \
  | jq -R '{pfx: ., password: env.PFX_PASSWORD, can_query: true, can_sign: true}' \
  | curl -s http://127.0.0.1:8080/v1/taxpayers/$TAXPAYER_ID/certificates \
      -H "Authorization: Bearer $API_KEY" \
      -H "Content-Type: application/json" \
      -d @- | tee /dev/stderr | jq -r .id)
unset PFX_PASSWORD
```

O worker confere o certificado em segundos. Consulte até `status` ser `active`; se for `rejected`, o motivo está em `rejection_reason`:

```bash
curl -s http://127.0.0.1:8080/v1/taxpayers/$TAXPAYER_ID/certificates/$CERTIFICATE_ID \
  -H "Authorization: Bearer $API_KEY" | jq
```

Fora do seu computador, envie sempre por HTTPS.

### Passo 6: emitir em homologação

```bash
ISSUANCE_ID=$(curl -s http://127.0.0.1:8080/v1/issuances \
  -H "Authorization: Bearer $API_KEY" \
  -H "Kubo-Environment: homologation" \
  -H "Idempotency-Key: pedido-1" \
  -H "Content-Type: application/json" \
  -d '{
    "taxpayer_id": "'"$TAXPAYER_ID"'",
    "competence_date": "'"$(date +%F)"'",
    "service": {
      "national_tax_code": "010101",
      "description": "Desenvolvimento de software",
      "municipality_code": "3550308"
    },
    "amounts": {"service": 1500.50},
    "iss": {"taxation": "taxable"}
  }' | tee /dev/stderr | jq -r .id)
```

- **ME/EPP do Simples:** acrescente `"simples_apuration": "all_in_simples"` ao pedido.
- **Já emite por outro sistema?** Acrescente `"series"` com um número de 1 a 89999 que ele não use.
- **`Idempotency-Key`:** use uma por nota, como o número do pedido no seu sistema.

Consulte até a situação ser final:

```bash
curl -s http://127.0.0.1:8080/v1/issuances/$ISSUANCE_ID \
  -H "Authorization: Bearer $API_KEY" | jq
```

| `status` | Significado |
|---|---|
| `received`, `signed`, `sent` | em andamento |
| `retrying` | a Sefin não respondeu com segurança; o worker continua tentando |
| `authorized` | nota emitida |
| `rejected` | a Sefin recusou; os motivos estão em `rejection` |
| `failed` | não foi emitida; o motivo está em `failure_reason` |

### Passo 7: baixar o XML

```bash
curl -s http://127.0.0.1:8080/v1/issuances/$ISSUANCE_ID/xml \
  -H "Authorization: Bearer $API_KEY" -o nota.xml
```

Essa é a sua primeira nota. O arquivo tem dados da empresa: não o coloque no repositório.

### Passo 8: cancelar

Só uma nota `authorized` pode ser cancelada, e o prazo depende do município:

```bash
curl -s http://127.0.0.1:8080/v1/issuances/$ISSUANCE_ID/cancel \
  -H "Authorization: Bearer $API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"reason": "issuance_error", "description": "Valor informado errado"}' | jq
```

`reason` pode ser `issuance_error`, `service_not_provided` ou `other`. A descrição tem de 15 a 255 caracteres. Consulte como no passo 6: a situação passa por `cancel-requested` e termina em `canceled`. Se a Sefin recusar, volta a `authorized`, com o motivo em `cancellation`.

Para parar tudo, use `Ctrl+C` nos dois processos e `make down`. Os dados são mantidos.

## Receber avisos

Em vez de consultar cada emissão, você pode ser avisado por **webhook**. Cada cliente tem um, configurado pela API:

```bash
curl -s -X PUT http://127.0.0.1:8080/v1/webhook \
  -H "Authorization: Bearer $API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"url": "https://seu-sistema.com.br/webhooks/nfse"}' | jq
```

O `secret` aparece **só nessa resposta**. Guarde-o: é com ele que seu sistema confere que o aviso veio daqui. Para testar, use `POST /v1/webhook/test` e veja o resultado em `GET /v1/webhook`.

Cada aviso é um `POST` com o evento em JSON. No seu sistema:

1. **Confira a assinatura** com o corpo exato que chegou, antes de ler o JSON. Em Python:

   ```python
   import hashlib, hmac, time

   def valid(secret: str, headers, body: bytes) -> bool:
       timestamp = headers["Kubo-Timestamp"]
       signed = timestamp.encode() + b"." + body
       expected = "v1=" + hmac.new(secret.encode(), signed, hashlib.sha256).hexdigest()
       recent = abs(time.time() - int(timestamp)) < 300
       return recent and hmac.compare_digest(expected, headers["Kubo-Signature"])
   ```

2. **Responda `2xx` em até 10 segundos** e processe depois. Sem isso, tentamos de novo por cerca de 24 horas.
3. **Ignore repetidos** pelo `Kubo-Event-Id`, e não conte com a ordem de chegada.

Nenhum aviso se perde: todos ficam em `GET /v1/events`, com ou sem webhook. Guarde o `next_cursor` e envie-o em `after` na próxima consulta.

O endereço precisa ser `https://` e público. Para testar com um sistema na sua máquina, descomente `WEBHOOK_ALLOW_PRIVATE_NETWORK=true` no `.env` e reinicie a API e o worker.

## Lista de municípios

`GET /v1/municipalities` mostra quais municípios aderiram ao emissor nacional, com filtros por `state`, `national_issuer` e `code`. A lista começa vazia e é preenchida à mão, com a chave do administrador:

```bash
curl -s -X PUT http://127.0.0.1:8080/v1/municipalities/3550308 \
  -H "Authorization: Bearer $ADMIN_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"name": "São Paulo", "national_issuer": true}' | jq
```

O código é o do IBGE, e o estado vem dele. Para vários de uma vez, crie `municipios.csv` com `código,nome,true` ou `false` em cada linha:

```bash
while IFS=, read -r code name issuer || [ -n "$code" ]; do
  jq -n --arg name "$name" --argjson issuer "$issuer" '{name: $name, national_issuer: $issuer}' \
    | curl -s -X PUT "http://127.0.0.1:8080/v1/municipalities/$code" \
        -H "Authorization: Bearer $ADMIN_API_KEY" -H "Content-Type: application/json" -d @- \
    | jq -c .
done < municipios.csv
```

Fonte para o preenchimento: [painel de adesões da Receita Federal](https://www.gov.br/nfse/pt-br/municipios/monitoramento-adesoes), coluna "Emissor Nacional". A lista só orienta e não bloqueia emissões. Município ausente quer dizer "não verificado".

## Documentação da API

Com a API rodando, abra <http://127.0.0.1:8080/docs>. A página, feita com [Scalar](https://github.com/scalar/scalar), mostra todas as rotas, campos e erros, e permite testar as requisições. Ela não carrega nem envia nada para fora do serviço.

A especificação OpenAPI fica em `/openapi.json` ([arquivo](resources/docs/openapi.json)) e serve para gerar clientes em outras linguagens. Os testes comparam a especificação com as rotas, as validações e as respostas reais.

> Requisições feitas pela página são reais: uma emissão em `production` tem valor fiscal.

## Se algo der errado

| Sintoma | O que fazer |
|---|---|
| `falta o arquivo .env` | rode `make env` |
| `database_unavailable` | rode `make up` |
| `401` | a chave está errada ou o cliente foi bloqueado. Rotas de clientes e o preenchimento de municípios exigem a chave do administrador; as demais, a do cliente |
| Falta `ADMIN_API_KEY` em `.env.api` | rode `make env`, que a acrescenta, e reinicie a API |
| `Defina XML_KEKS` ao ligar | rode `make env`, que acrescenta a chave, e guarde uma nova cópia de `.env.worker` |
| `503 archive_unavailable` | o R2 não respondeu ou recusou o acesso; o log da API mostra o motivo |
| `400 invalid_environment` | envie `Kubo-Environment: homologation` ou `production` |
| `409 no_signing_certificate` | repita o passo 5; o certificado pode ter vencido |
| `409 idempotency_key_reused` | essa chave já foi usada com outros dados; use outra |
| `422 invalid_input` | `details` mostra o problema de cada campo |
| Parado em `received` ou `pending` | o worker não está rodando |
| Certificado recusado: `different_holder` | o documento do certificado não é o da empresa cadastrada |
| Aviso não chega | veja `last_failure` em `GET /v1/webhook`; `address_not_allowed` indica endereço interno |
| Emissão `rejected` com `dps_number_taken` | outro sistema já usou esse número; escolha outra `series` |

## Referência

### Rotas
As de `/v1` exigem `Authorization: Bearer <chave>`: a do administrador em `/v1/clients` e para preencher municípios, a do cliente nas demais.

| Rota | Uso |
|---|---|
| `GET /health` | situação da API e do banco |
| `GET /docs`, `GET /openapi.json` | documentação |
| `POST`, `GET /v1/clients` | criar e listar clientes |
| `POST /v1/clients/{id}/rotate-key` | trocar a chave |
| `DELETE /v1/clients/{id}` | bloquear |
| `POST /v1/taxpayers` | cadastrar contribuinte |
| `GET`, `PATCH /v1/taxpayers/{id}` | consultar e alterar |
| `POST /v1/taxpayers/{id}/certificates` | enviar certificado |
| `GET`, `DELETE /v1/taxpayers/{id}/certificates/{id}` | consultar e revogar |
| `POST /v1/issuances` | emitir; exige `Kubo-Environment` e `Idempotency-Key` |
| `GET /v1/issuances/{id}` | consultar |
| `GET /v1/issuances/{id}/xml` | XML da nota |
| `POST /v1/issuances/{id}/cancel` | cancelar |
| `GET /v1/issuances/{id}/cancellation/xml` | XML do evento de cancelamento |
| `PUT`, `GET`, `DELETE /v1/webhook` | configurar, consultar e remover o webhook |
| `POST /v1/webhook/rotate-secret` | trocar o segredo |
| `POST /v1/webhook/test` | enviar um evento de teste |
| `GET /v1/events` | listar os eventos |
| `GET /v1/municipalities` | listar municípios e a adesão ao emissor nacional |
| `PUT`, `DELETE /v1/municipalities/{code}` | preencher a lista; chave do administrador |

A mesma instalação atende homologação e produção; quem escolhe é cada emissão ([ADR-0012](docs/adr/0012-ambiente-por-requisicao.md)). Os campos de cada rota estão em `/docs`, e as regras fiscais em [regras da DPS](docs/specs/regras-da-dps.md).

### Configuração

| Arquivo | Conteúdo | Quem recebe |
|---|---|---|
| `.env` | banco, porta, endereço e buckets do R2 | API, worker e migrações |
| `.env.api` | chave do administrador, chave pública de envio de certificados e chave mestra dos XMLs | só a API |
| `.env.worker` | chaves mestras dos certificados e dos XMLs, e chave privada de envio | só o worker |

O Makefile carrega os arquivos sozinho, e nenhum vai para o repositório. Uma variável já definida no terminal tem prioridade: `HTTP_PORT=9000 make api`. Todas as opções estão em [`resources/config.edn`](resources/config.edn).

### Guardar os XMLs no Cloudflare R2

É opcional. Sem o R2, os XMLs ficam cifrados no banco. Ao ligá-lo, os que já existem são enviados também.

1. Na Cloudflare, crie dois buckets privados, um para cada ambiente, com a localização `enam`, a mais próxima do Brasil.
2. No bucket de produção, crie uma regra de bloqueio (*bucket lock*) para o prefixo `xml/`, com 5 anos de retenção. Ela impede apagar notas, até por engano.
3. Crie dois tokens de API do R2 restritos a esses buckets: um só de leitura, para a API, e um de leitura e escrita, para o worker.
4. Em `.env`, com o endereço S3 da sua conta:

   ```
   R2_ENDPOINT=https://ID_DA_CONTA.r2.cloudflarestorage.com
   R2_BUCKET_HOMOLOGATION=kubo-nfse-homologation
   R2_BUCKET_PRODUCTION=kubo-nfse-production
   ```

5. Em `.env.api`, o token de leitura; em `.env.worker`, o de leitura e escrita:

   ```
   R2_ACCESS_KEY_ID=...
   R2_SECRET_ACCESS_KEY=...
   ```

6. Reinicie a API e o worker. Uma configuração incompleta impede a partida e diz o que falta.

**Para abrir um XML do R2 são necessários a chave mestra e o banco**, que guarda a chave de cada arquivo. Mantenha cópias dos dois fora do servidor.

## Desenvolvimento
- `make` lista todos os comandos.
- `make -j4 check` roda lint, formatação e testes. Rode antes de abrir um PR; os testes de integração precisam de `make up`.
- Mensagens de commit seguem o [`AGENTS.md`](AGENTS.md), para pessoas e agentes de IA.
- Nenhum segredo, certificado ou XML real de contribuinte no repositório: apenas fixtures anonimizadas.

## Licença
[Apache License 2.0](LICENSE).
