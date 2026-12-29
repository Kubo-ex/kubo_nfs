# kubo_nfse

Motor open source de NFS-e no **padrão nacional** (Sefin Nacional / Ambiente de Dados Nacional): captura de notas de serviços tomados e emissão de notas de serviços prestados, com suporte aos grupos de IBS/CBS da reforma tributária.

> Status: em desenvolvimento. A fundação está pronta; emissão e captura ainda não ([roadmap](docs/roadmap.md)).

## Escopo
- Captura de NFS-e pela API de distribuição do Ambiente de Dados Nacional (por NSU).
- Emissão: DPS no layout nacional, assinatura XML com certificado A1, envio, consulta, cancelamento, substituição e DANFSe.
- Fora do escopo: webservices próprios de prefeituras fora do padrão nacional.

## Desenvolvimento
Requer JDK 25, [Clojure CLI](https://clojure.org/guides/install_clojure) e Docker (só para o PostgreSQL local).

```bash
make env                   # cria os env files com chaves novas
make up                    # PostgreSQL local
make migrate
make client NAME="Kubo"    # mostra a chave de API uma única vez
make api                   # http://127.0.0.1:8080/health
make worker                # em outro terminal
```

`make` lista todos os comandos. Antes de abrir um PR, rode `make -j4 check`.

### Homologação ou produção
A mesma instância atende os dois ambientes. Quem escolhe é cada requisição de emissão ou captura, pelo cabeçalho `Kubo-Environment: homologation` ou `Kubo-Environment: production`, obrigatório nessas rotas ([ADR-0012](docs/adr/0012-ambiente-por-requisicao.md)).

### Configuração
O Makefile carrega os env files sozinho. Uma variável já definida no terminal tem prioridade: `HTTP_PORT=9000 make api`.

| Arquivo | Conteúdo | Quem recebe |
|---|---|---|
| `.env` | banco, porta | API, worker e comandos |
| `.env.api` | chave pública de envio de certificados | só a API |
| `.env.worker` | chave mestra dos certificados e chave privada de envio | só o worker |

Nenhum deles vai para o repositório. **Guarde uma cópia de `.env.worker` fora do servidor**: sem a chave mestra, os certificados guardados não abrem mais. Todas as variáveis estão em [`resources/config.edn`](resources/config.edn).

## Regras do repositório
- Nenhum segredo, certificado ou XML real de contribuinte no repositório: apenas fixtures anonimizadas.
- Mensagens de commit seguem o padrão de [`AGENTS.md`](AGENTS.md), para pessoas e agentes de IA.

## Licença
[Apache License 2.0](LICENSE).
