# Origem dos XSDs

Arquivos oficiais do Sistema Nacional NFS-e, sem alteração. São documentos públicos do governo federal; `xmldsig-core-schema.xsd` é o schema do W3C (XML Signature), redistribuído pelo próprio governo no pacote.

| Campo | Valor |
|---|---|
| Pacote | `esquemas-xsd-producao-restrita-20261208.zip` |
| URL | https://www.gov.br/nfse/pt-br/biblioteca/documentacao-tecnica/producao-restrita/esquemas-xsd-producao-restrita-20261208.zip/@@download/file |
| Baixado em | 2026-12-17 |
| Tamanho | 40174 bytes |
| SHA-256 do zip | `1674752917cda3f7d7ba318c4550e2dd9a1c5af93009680f24f42616db4529e3` |
| Versão do leiaute | 1.02 (NT009). `TVerNFSe` aceita apenas `1.02` |

## SHA-256 dos arquivos (`1.02/`)

```
eec2bfbf7b00e1b098f72d097a2d7a1bb103340ccd760bdfea1d539a5f7b6826  CNC_v1.00.xsd
9a63a03fc220eb1859075354fd32e7acd96c0903ee905c5dd0ca928074c25a07  DPS_v1.02.xsd
c0ff9343af22ba9672882eddffa1f0c8a5718da6aa00e644dfbb436088898d90  NFSe_v1.02.xsd
72152f2610bc515d3b7a7ea51def03b2786c09c3c8d57487e7c62493e5de9e38  evento_v1.02.xsd
4577cd8b7ecfa97cf7feb48b34be9c03c67732895768528cc7d7833f37357a03  pedRegEvento_v1.02.xsd
9c71b0764f40c4e0265ce4175e31b8f1654880fbd2f5739fc7c2b44981b709f8  tiposCnc_v1.02.xsd
e54883863f2add2dd7e14586cfc56519e2a79422e0d8bca113e962b921effe77  tiposComplexos_v1.02.xsd
4e9ddebf9b88fc1841bda6658d8fce74a86041609372eb73b2add73bfc20faf0  tiposEventos_v1.02.xsd
62b3de90b9678a587b00da737866399157c11368e3a673686d6ea65f275b9a6a  tiposSimples_v1.02.xsd
8c9792a056aedcadfc95bf16f2d7448a35da40df71533e20aea37d0329980c48  xmldsig-core-schema.xsd
```

## Como atualizar
Baixar o pacote novo, criar uma pasta para a versão (ex.: `1.03/`), registrar aqui URL, data e hashes. Nunca editar um XSD à mão.

**Falta:** o pacote da versão **1.01** (NT004 + NT007), que continua aceita em produção em paralelo com a 1.02.
