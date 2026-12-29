# Emissão e eventos

## Versões do leiaute 🟢
Página de documentação técnica (16/12/2026): produção tem **dois endpoints em paralelo**, leiaute **1.01** (NT004 + NT007) e **1.02** (NT009).

- O pacote baixado só tem a 1.02, e `TVerNFSe` aceita apenas `"1.02"`.
- 🔴 O calendário de desligamento da 1.01 "será publicado no portal".
- **Decisão proposta:** emitir só em 1.02 desde o início. Se o município ou o regime exigir 1.01, tratar como exceção. Na captura, ler as duas versões.

## API da Sefin Nacional
| Operação | Rota | Confiança |
|---|---|---|
| Emitir | `POST /nfse`, corpo `{"dpsXmlGZipB64": "…"}`, resposta síncrona | 🟢 Swagger da Sefin (cópia pública) |
| Consultar NFS-e | `GET /nfse/{chaveAcesso}` | 🟢 manual Municípios v1.2 |
| Chave a partir da DPS | `GET /dps/{id}` | 🟢 idem |
| DPS já virou nota? | `HEAD /dps/{id}` | 🟢 idem |
| Registrar evento | `POST /nfse/{chaveAcesso}/eventos`, síncrono, XML do pedido assinado dentro do JSON | 🟢 idem, item 1.4 |
| Consultar evento | `GET /nfse/{chave}/eventos/{tipo}/{seq}` | 🟢 Swagger. As formas sem `{seq}` estão no manual, mas não no Swagger 🟡 |

Hosts 🟢: `https://sefin.producaorestrita.nfse.gov.br/SefinNacional` (homologação) e `https://sefin.nfse.gov.br/SefinNacional` (produção).

Fonte do contrato: Swagger "API NFS-e - Sefin Nacional v1", que exige certificado no site oficial; lido em 2026-12-29 na cópia do projeto [nfse-nacional/nfse-php](https://github.com/nfse-nacional/nfse-php/tree/main/references/api-specs). Reconferir na origem quando houver certificado de teste.

### Respostas
| Pedido | HTTP | Corpo |
|---|---|---|
| Emitir | 201 | `tipoAmbiente`, `idDps`, `chaveAcesso`, `nfseXmlGZipB64`, `alertas[]` |
| Emitir | 400 | `erros[]` com `codigo`, `descricao`, `complemento` |
| Emitir | 403 | certificado recusado |
| Emitir | 500 | falha no processamento |
| `GET /dps/{id}` | 200 / 404 | `idDps` e `chaveAcesso` / `erro` |
| `GET /nfse/{chave}` | 200 / 404 | `chaveAcesso` e `nfseXmlGZipB64` / `erro` |

Há relatos de `Codigo` e `Descricao` com maiúscula 🟡: lemos as chaves sem diferenciar.

### Eventos
- Registrar: corpo `{"pedidoRegistroEventoXmlGZipB64": "…"}`; `201` com `eventoXmlGZipB64`; `400` com `erro`.
- Consultar: `200` com `eventoXmlGZipB64` segundo o Swagger; há relato de uma lista `eventos[].arquivoXml` 🟡. Lemos os dois formatos.
- O cancelamento usa sempre a sequência 1: só acontece uma vez por nota 🟢.
- `E0840` 🟡: já existe evento vinculado à nota. Não dependemos do código: toda recusa leva à consulta do evento.
- 🔴 Prazo para cancelar: varia por município e não está publicado num só lugar. Quem recusa é a Sefin.

### Conexão
- mTLS com o A1. Os servidores usam TLS 1.2 e certificados em que o JDK já confia 🟢.
- O servidor (IIS) completa a conexão sem pedir certificado e responde 403 🟢; tudo indica que o pede por renegociação depois de ler a requisição 🟡. Nosso cliente suporta as duas formas, testadas com um servidor local.
- Não usar `HttpsURLConnection`: ele reenvia o `POST` sozinho quando a conexão cai.

### Quando a resposta não chega
Timeout, 500, conexão cortada ou resposta que não corresponde à DPS viram `:unknown-result`: **a nota pode existir**. Antes de reenviar, `GET /dps/{id}`. Só um 404 com o JSON da Sefin prova que não há nota.

A recusa `E0014` 🟡 significa que já existe nota para a mesma série e número: também leva à consulta por DPS, não a um erro para o cliente.

## Eventos (`tiposEventos_v1.02.xsd`) 🟢
| Código | Evento | Quem usa |
|---|---|---|
| `e101101` | Cancelamento | nós (Marco 1) |
| `e105102` | Cancelamento por substituição | nós (Marco 3) |
| `e101103` | Pedido de análise fiscal para cancelamento | depois |
| `e105104` / `e105105` | Cancelamento deferido / indeferido por análise fiscal | só leitura |
| `e202201` / `e203202` / `e204203` | Confirmação do prestador / tomador / intermediário | depois |
| `e205204` | Confirmação tácita | só leitura |
| `e202205` / `e203206` / `e204207` | Rejeição do prestador / tomador / intermediário | depois |
| `e205208` | Anulação da rejeição | só leitura |
| `e305101` / `e305102` / `e305103` | Cancelamento, bloqueio e desbloqueio por ofício | só leitura (o município registra) |

O autor do pedido (`CNPJAutor` ou `CPFAutor`) é quem figura na nota. O XSD diz que o procurador pode ser autor quando é pessoa física (CPF).

## Emissão por representante (`emitRepres`) 🟡
- NT009 item 2.18 e `TCEmitRepres` no XSD: grupo **dentro de `infNFSe`**, ou seja, preenchido pela Sefin na nota gerada, com `indRepresentacao` (1, 2 ou 3) e o CPF/CNPJ do representante.
- Indica que a DPS pode ser assinada pelo certificado de um representante (procurador), não do prestador.
- 🔴 Significado de cada `indRepresentacao` e como a procuração é cadastrada: não publicados.
- **Por que importa:** se o Kubo puder emitir como procurador com um único certificado próprio, a custódia do A1 de cada cliente (ADR-0007) deixa de ser obrigatória. Acompanhar; não muda o Marco 1.

## Campos da NT 009 que ainda não existem no XSD 🟢
A nota técnica descreve campos que **não estão no pacote 20261208** (conferido em 2026-12-29); o XSD é o que vale para emitir:
- `finNFSe` 1 e 2 (notas de crédito e débito), `tpNFSeDebito`, `tpNFSeCredito`, `gIBSCBSAjuste`. O XSD só aceita `finNFSe = 0`.
- `opSimpNac = 4` (optante pendente), `regApIBSCBSSN` (IBS/CBS pelo Simples ou pelo regime regular) e `cAtvSN`. Fontes não oficiais citam uma "Release 4", ainda sem XSD e com data incerta 🟡.

**Por que importa:** `regApIBSCBSSN` é a escolha Simples puro × híbrido (tese B do Kubo). Até o XSD novo sair, a nota não informa essa opção. Acompanhar o portal.
