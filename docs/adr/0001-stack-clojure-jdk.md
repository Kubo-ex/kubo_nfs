# ADR-0001: Stack — Clojure sobre o JDK 25, com o mínimo de dependências

- **Status:** Accepted
- **Data:** 2026-12-17

## Contexto
O `kubo_nfse` é um motor open source de NFS-e no padrão nacional: monta e assina a DPS, fala com a Sefin Nacional e com o Ambiente de Dados Nacional (ADN) usando certificado A1 em mTLS, guarda XMLs e notifica clientes. O projeto que o originou (Kubo) segue a diretriz de depender o mínimo possível de serviços e bibliotecas externas.

## Opções
1. **Clojure no JDK** — o JDK já traz assinatura XML, validação XSD, cliente HTTP com mTLS e criptografia; dados imutáveis e REPL ajudam em transformação de documentos.
2. **Elixir** (mesma stack do monorepo Kubo) — uma linguagem só para o revisor, mas assinatura XMLDSig e XSD exigiriam bibliotecas pouco maduras ou NIFs.
3. **Java/Kotlin** — mesmo JDK, mais verboso e com menos ênfase em dados imutáveis.

## Decisão
Opção 1: **Clojure 1.12 sobre o JDK 25 (LTS)**, com Clojure CLI (`deps.edn`) e `tools.build`.

**Do próprio JDK (sem dependência externa):**

| Necessidade | API do JDK |
|---|---|
| Assinatura XML (XMLDSig) | `javax.xml.crypto.dsig` |
| Validação por XSD | `javax.xml.validation` |
| Parse e serialização de XML | `javax.xml.parsers` / `javax.xml.transform` (com proteção contra XXE) |
| HTTPS com certificado de cliente | `java.net.http.HttpClient` + `KeyStore` PKCS12 + `SSLContext` |
| Criptografia de envelope | `javax.crypto` (AES-256-GCM) |
| gzip e base64 | `java.util.zip`, `java.util.Base64` |

**Bibliotecas Clojure (lista fechada; nova dependência exige justificativa no PR):**
`next.jdbc` + `honeysql` (Postgres), `migratus` (migrações), `reitit` + `ring-jetty-adapter` (HTTP), `malli` (esquemas e validação), `integrant` (ciclo de vida do sistema), `clojure.data.json`, `clojure.tools.logging` + backend de log, driver `org.postgresql/postgresql`.

**Banco:** PostgreSQL.

## Consequências
- ➕ As partes mais delicadas (assinatura, mTLS, criptografia) usam código mantido pelo próprio JDK.
- ➕ Superfície de dependências pequena, mais fácil de auditar num projeto público.
- ➖ O produto Kubo passa a ter duas linguagens (Elixir no monorepo, Clojure aqui), com um único revisor. Mitigação: contrato versionado entre os serviços e testes fortes nos dois lados.
- ➖ XMLDSig no JDK exige atenção à canonicalização exigida pelo padrão nacional 🟡 — cobrir com testes contra exemplos oficiais.
