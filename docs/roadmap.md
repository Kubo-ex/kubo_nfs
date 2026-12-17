# Roadmap — kubo_nfse

> Confiança: 🟢 verificado · 🟡 provável · 🔴 a validar.

## Marco 0 — Validar as especificações oficiais (antes de qualquer código)
- [ ] Baixar e versionar em `resources/xsd/` os leiautes e XSDs oficiais vigentes da DPS/NFS-e (incluindo IBS/CBS) e dos eventos.
- [ ] Confirmar:
  - 🟡 formato de envio à Sefin Nacional (DPS assinada, gzip + base64 em JSON) e autenticação mTLS;
  - 🟡 composição do ID da DPS (45) e da chave de acesso (50);
  - 🟡 cancelamento por evento e substituição por nova DPS referenciando a original;
  - 🟡 algoritmo e canonicalização da assinatura XMLDSig exigidos;
  - 🔴 versão do leiaute com IBS/CBS vigente em 2027;
  - 🔴 limites de requisição e intervalo mínimo de consulta no ADN;
  - 🔴 se o DANFSe (PDF) vem da API ou precisa ser gerado;
  - 🔴 endereços e requisitos do ambiente de homologação;
  - 🟡 suporte do R2 a `PUT` condicional (`If-None-Match`) e bucket lock; região/jurisdição do R2; 🔴 custo mensal no volume do piloto.
- [ ] Atualizar `data-model.md` e `architecture.md` com o que mudar.

## Marco 1 — Emissão em homologação ([ADR-0008](adr/0008-primeiro-marco-emissao-homologacao.md))
1. Fundação: `deps.edn`, Integrant, config, migrações, CI (testes + lint), processos `api` e `worker`.
2. Fila de jobs e outbox no Postgres.
3. Clientes de API (chave por hash) e contribuintes.
4. Custódia do A1: envelope AES-256-GCM, KEK só no worker, auditoria, upload seguro.
5. Armazenamento de XML no R2: cliente S3 próprio (SigV4), cifragem no cliente, `PUT` condicional, jobs de órfãos e verificação (ADR-0009).
6. Domínio: montagem e validação da DPS, ID da DPS, máquina de estados.
7. Assinatura XMLDSig + validação XSD + cliente mTLS da Sefin.
8. `POST /v1/issuances` → emitir, consultar, cancelar em homologação.
9. Webhooks HMAC + feed `/v1/events`.
10. Especificação OpenAPI do `/v1`.

**Pronto quando:** uma nota é emitida, consultada e cancelada em homologação ponta a ponta, com eventos entregues e testes automatizados cobrindo domínio, idempotência e falhas de rede.

## Marco 2 — Captura no ADN
- Cursor por NSU, job recorrente, deduplicação por chave de acesso, evento `document.captured`.
- Consumo pelo monorepo Kubo (tese A).

## Marco 3 — Produção e abertura do projeto
- Substituição de NFS-e, DANFSe, alertas de vencimento do certificado.
- Endurecimento de produção: backups testados, monitoramento, runbook de recuperação.
- `SECURITY.md`, `CONTRIBUTING.md`, documentação para integradores externos.
