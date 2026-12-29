# Roadmap — kubo_nfse

> Confiança: 🟢 verificado · 🟡 provável · 🔴 a validar.

## Marco 0 — Validar as especificações oficiais ✅ (2026-12-17)
Resultado em [`docs/specs/`](specs/README.md); XSDs 1.02 em `resources/xsd/`.
- 🟢 ID da DPS (45), chave de acesso (50, alfanumérica), CNPJ alfanumérico, posição da assinatura, eventos, consultas por DPS, captura por NSU (lotes de 50, espera de 1 h), DANFSe gerado por nós, comportamento do R2.
- 🟢 Rota de emissão (`POST /nfse`, gzip + base64). 🟡 Algoritmos da assinatura: confirmar na primeira emissão em homologação.
- 🔴 Pendências que dependem de certificado A1 de teste: Swagger do ADN para contribuintes, requisitos de cadastro em produção restrita.
- 🔴 Calendário de desligamento do leiaute 1.01; regras do `emitRepres` (emissão por procurador).

## Marco 1 — Emissão em homologação ([ADR-0008](adr/0008-primeiro-marco-emissao-homologacao.md))
1. ✅ Fundação: `deps.edn`, Integrant, config, migrações, CI (testes + lint), processos `api` e `worker`. O esquema entra por migração junto com cada item abaixo.
2. ✅ Fila de jobs e registro de eventos (outbox) no Postgres.
3. ✅ Clientes de API (chave por hash, criados em `/v1/clients` pelo administrador) e contribuintes.
4. ✅ Custódia do A1: envelope AES-256-GCM, KEK só no worker, auditoria, upload seguro, revogação. Falta recifrar por job na troca da KEK.
5. ✅ Armazenamento de XML no R2: cliente S3 próprio (SigV4), cifragem no cliente, `PUT` condicional e verificação (ADR-0009). Falta provar contra um bucket real e ligar o bucket lock (ADR-0010), e recifrar por job na troca da chave.
6. ✅ Domínio: montagem da DPS e validação no XSD, ID da DPS, máquina de estados. O que é emitido e as regras a confirmar: [specs/regras-da-dps.md](specs/regras-da-dps.md).
7. ✅ Assinatura XMLDSig + validação XSD + cliente mTLS da Sefin (emitir, consultar por DPS e por chave). Falta provar contra a Sefin real, com certificado de teste.
8. ✅ `POST /v1/issuances`: emitir, consultar, baixar o XML e cancelar. Falta provar contra a Sefin real, com certificado de teste.
9. ✅ Webhooks HMAC + feed `/v1/events`, configurados pela API.
10. ✅ Especificação OpenAPI do `/v1`, com página de documentação em Scalar.

**Pronto quando:** uma nota é emitida, consultada e cancelada em homologação ponta a ponta, com eventos entregues e testes automatizados cobrindo domínio, idempotência e falhas de rede.

## Marco 2 — Captura no ADN
- Cursor por NSU (lotes de 50, espera de 1 h quando não há novidade, início por `PrimeiroNSU`), job recorrente, deduplicação por chave de acesso, evento `document.captured`.
- Consumo pelo monorepo Kubo (tese A).

## Marco 3 — Produção e abertura do projeto
- Substituição de NFS-e (evento `e105102`), DANFSe gerado por nós conforme NT008 (PDF + QR Code, sem API externa), alertas de vencimento do certificado.
- Endurecimento de produção: backups testados, monitoramento, runbook de recuperação.
- `SECURITY.md`, `CONTRIBUTING.md`, documentação para integradores externos.
