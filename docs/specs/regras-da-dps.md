# Regras de preenchimento da DPS

O XSD valida formato e ordem; as regras de negócio da Sefin (códigos `E….`) ficam no anexo de regras do leiaute (`AnexoVI-LeiautesRN_RTC_IBSCBS`), que ainda **não conferimos**. Esta página diz de onde veio cada regra que aplicamos.

## O que emitimos hoje
Prestador emitindo (`tpEmit = 1`) nota regular (`finNFSe = 0`), serviço prestado no Brasil, tomador brasileiro ou não informado, que também é o destinatário (`indDest = 0`).

**Recusado com erro claro, nunca ignorado:** exportação e tomador estrangeiro, obra, evento, imóvel e condomínio, ajustes de base de cálculo, benefício municipal, exigibilidade suspensa, intermediário, PIS/COFINS/CSLL, diferimento e crédito presumido de IBS/CBS, substituição (Marco 3).

## Alíquota do ISS (`pAliq`) 🟡
Fonte: [espelho não oficial dos códigos](https://buscadorncm.com.br/nfse/tags-xml/paliq).

| Código | Regra | Onde |
|---|---|---|
| `E0595` | no máximo 5% | nós |
| `E0600` | proibida para MEI | nós |
| `E0602` | proibida em imunidade, exportação e não incidência | nós |
| `E0604` | proibida com regime especial (1 a 6, 9) | nós |
| `E0625`, `E0631` | proibida para ME/EPP com ISS pelo Simples e sem retenção | nós |
| `E0621`, `E0628` | obrigatória para ME/EPP com ISS pelo Simples e com retenção | nós |
| `E0617`, `E0619`, `E0635` | dependem de o convênio do município estar ativo | Sefin |
| `E0621`, `E0628` | mínimo de 1,8% | Sefin |

## IBS/CBS
- 🟢 `CST` e `cClassTrib` são obrigatórios dentro do grupo; `cIndOp` e `gIBSCBS` dependem do indicador `ind_gIBSCBS` da tabela de CST e não vão nos CSTs 400, 410 e 820 ([NT 009](https://www.gov.br/nfse/pt-br/biblioteca/documentacao-tecnica/rtc/nt-009-se-cgnfse-v1-02.pdf), item 2.16).
- 🟡 Quando há `cIndOp`, enviamos `gIBSCBS` vazio: todos os filhos dele são opcionais no XSD e só servem a casos que ainda não emitimos. Confirmar em homologação.
- 🟡 Os três primeiros dígitos de `cClassTrib` são o `CST`.
- 🔴 A partir de quando o grupo é obrigatório, e para quais regimes.

## Decisões nossas
- Nome e endereço do prestador não são enviados: são opcionais no XSD, e a Sefin tem o cadastro. 🟡
- ME/EPP precisa informar `simples_apuration` (`regApTribSN`): o XSD deixa opcional, mas a regra da alíquota depende dele, e não escolhemos um regime tributário em silêncio.
- Sem `approximate_taxes`, enviamos `indTotTrib = 0`. 🟡 Falta confirmar se a Sefin aceita isso para optantes do Simples.
- Valores com ponto flutuante ou mais de duas casas são recusados: não arredondamos valor fiscal.

- Série de 1 a 89999, o que o XSD aceita; padrão 1.

## A confirmar no anexo oficial 🔴
Inscrição municipal obrigatória ou proibida; nome e endereço do tomador; `dCompet` posterior a `dhEmi`; faixas de série para emissão por API.
