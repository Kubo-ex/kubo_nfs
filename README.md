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
docker compose up -d --wait
export DB_PASSWORD=kubo_nfse_dev   # senha só do banco local
clojure -M:run migrate
clojure -M:run create-client "Kubo"   # mostra a chave uma única vez
clojure -M:run api                 # http://127.0.0.1:8080/health
clojure -M:run worker
```

| Comando | O que faz |
|---|---|
| `clojure -M:test:unit` | Testes sem banco |
| `clojure -M:test:integration` | Testes com PostgreSQL, em bancos descartáveis |
| `clojure -M:lint` | clj-kondo |
| `clojure -M:fmt check src test build.clj` | Formatação (`fix` para corrigir) |
| `clojure -T:build uber` | Gera `target/kubo_nfse.jar` |

As variáveis de ambiente estão em [`resources/config.edn`](resources/config.edn).

## Regras do repositório
- Nenhum segredo, certificado ou XML real de contribuinte no repositório: apenas fixtures anonimizadas.

## Licença
[Apache License 2.0](LICENSE).
