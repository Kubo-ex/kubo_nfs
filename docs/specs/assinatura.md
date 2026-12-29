# Assinatura XMLDSig

## Posição do elemento `Signature` 🟢
Fonte: `tiposComplexos_v1.02.xsd` e `tiposEventos_v1.02.xsd`.

| Documento | Estrutura | `Signature` |
|---|---|---|
| DPS (`TCDPS`) | `infDPS`, depois `ds:Signature` | `minOccurs="0"` |
| NFS-e (`TCNFSe`) | `infNFSe`, depois `ds:Signature` | obrigatório (assinada pela Sefin) |
| Pedido de evento (`TCPedRegEvt`) | `infPedReg`, depois `ds:Signature` | `minOccurs="0"` |
| Evento (`TCEvento`) | `infEvento`, depois `ds:Signature` | obrigatório |

A assinatura é **irmã** do grupo `inf*`, dentro do elemento raiz, e referencia o atributo `Id` do grupo (`URI="#DPS…"`).

O XSD aceita DPS sem assinatura. 🟡 Na emissão por API do contribuinte a assinatura é exigida (relatos de rejeição sem ela); o `minOccurs="0"` existe por causa dos emissores públicos.

## Algoritmos 🟡
Não estão no XSD. Projetos open source que já emitem em produção restrita usam:
- Assinatura envelopada (`enveloped-signature`).
- `RSA-SHA256` e digest `SHA-256`.
- Canonicalização **exclusiva** (`http://www.w3.org/2001/10/xml-exc-c14n#`). Há relato de rejeição `E0714` com C14N inclusiva.
- Assinatura dentro de `infDPS` é rejeitada com `E1235`.

Fontes não oficiais: [heviane/nfse-nacional-api #6](https://github.com/heviane/nfse-nacional-api/issues/6), [cassao29/nfse-br #53](https://github.com/cassao29/nfse-br/pull/53), [MHaas22/Ferramentas #14](https://github.com/MHaas22/Ferramentas/pull/14).

**Como confirmar:** primeira emissão em homologação com certificado de teste (Marco 1, passo 7). O código deixa algoritmo e canonicalização como constantes num único lugar, `platform/xml/sign.clj`.

## Como assinamos
- Só o certificado do titular vai em `KeyInfo/X509Data`, sem a cadeia 🟡.
- O XML é serializado e relido antes de assinar: no DOM montado em memória faltam as declarações de namespace que entram no cálculo.
- `SignatureValue` e `X509Certificate` saem em uma linha só; o JDK os quebraria com `&#13;`.
- Depois de assinado, o XML é guardado e enviado como está: reformatar invalida a assinatura.
- Conferido em 2026-12-29 também com `xmllint` e `openssl`, fora do JDK 🟢.
