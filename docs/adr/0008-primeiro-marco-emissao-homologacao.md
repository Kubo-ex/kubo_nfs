# ADR-0008: 1º marco — emissão em homologação

- **Status:** Accepted
- **Data:** 2026-12-17

## Contexto
Captura (ADN) e emissão (Sefin Nacional) são as duas capacidades do serviço. A emissão concentra os maiores riscos técnicos: montagem da DPS no layout com IBS/CBS, assinatura XMLDSig com a canonicalização correta, mTLS e tratamento de rejeições.

## Opções
1. **Emissão em homologação primeiro** — ataca o maior risco técnico logo de início.
2. **Captura no ADN primeiro** — entrega antes o que a tese A do Kubo consome, mas não valida assinatura de XML.

## Decisão
Opção 1. O marco está concluído quando, no **ambiente de homologação**, o serviço consegue:
1. cadastrar um contribuinte de teste e seu certificado A1;
2. emitir uma NFS-e a partir de uma requisição `POST /v1/issuances`;
3. consultar a nota autorizada e guardar o XML;
4. cancelar a nota;
5. notificar cada passo por webhook e pelo feed de eventos.

Pré-requisito: baixar os manuais, leiautes e XSDs oficiais vigentes para `resources/xsd/` e confirmar os pontos marcados 🟡/🔴 em [`../roadmap.md`](../roadmap.md).

## Consequências
- ➕ O componente de assinatura e mTLS validado aqui é reaproveitado pela captura.
- ➖ A captura (que a tese A do Kubo consome) fica para o 2º marco.
- ⚠️ Requer um certificado A1 de teste válido para homologação, que nunca entra no repositório.
