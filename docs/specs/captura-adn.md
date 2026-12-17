# Captura no ADN (distribuição por NSU)

Fonte: Manual API ADN Municípios v2.1 (23/11/2026). O manual equivalente para contribuintes devolveu 401; as regras abaixo são as do município e valem para nós como 🟡 até ler a versão de contribuintes.

| Ponto | Regra |
|---|---|
| Lote | `GET /DFe/{UltimoNSU}` devolve **até 50** documentos após o NSU informado 🟢 |
| Documento avulso | `GET /DFe/{NSU}` 🟢 |
| Ponto de partida | `GET /DFe/PrimeiroNSU/{data}` devolve o primeiro NSU a partir de uma data 🟢 |
| Escopo | NSU **por CPF/CNPJ do ator**: o contribuinte recebe notas em que é prestador, tomador ou intermediário 🟢 |
| Espera | Quando `ultNSU == maxNSU` (nada novo), **esperar no mínimo 1 hora** antes de consultar de novo 🟢 (município) / 🟡 (contribuinte) |
| Formato | Documentos em XML compactado (gzip + base64) 🟡 |

## Impacto no desenho
- `capture_cursors`: depois de um lote vazio ou de `ultNSU == maxNSU`, gravar `next_allowed_at = now() + 1 hora`. Com lote cheio (50), continuar sem esperar.
- Primeira captura de um contribuinte: usar `PrimeiroNSU/{data}` para não varrer desde o zero.
- A deduplicação por chave de acesso continua necessária: a mesma nota pode chegar como prestador e como tomador para contribuintes diferentes do mesmo cliente de API.
- `fiscal_documents.role` ganha `intermediary`.
