# Especificações confirmadas (Marco 0)

Registro do que foi conferido nas fontes oficiais antes de escrever código. Cada ponto traz a fonte e a data da leitura.

> 🟢 confirmado em fonte oficial · 🟡 provável (fonte não oficial ou indireta) · 🔴 sem confirmação

| Arquivo | Assunto |
|---|---|
| [identificadores.md](identificadores.md) | ID da DPS, chave e ID da NFS-e, IDs de eventos, CNPJ alfanumérico |
| [assinatura.md](assinatura.md) | XMLDSig: onde fica, algoritmos |
| [emissao-e-eventos.md](emissao-e-eventos.md) | API da Sefin Nacional, versões do leiaute, eventos |
| [regras-da-dps.md](regras-da-dps.md) | Regras de preenchimento da DPS: o que emitimos e o que falta confirmar |
| [captura-adn.md](captura-adn.md) | Distribuição por NSU no ADN |
| [danfse.md](danfse.md) | PDF da nota (DANFSe) |
| [r2.md](r2.md) | Cloudflare R2 |

## Fontes (lidas em 2026-12-17)

| Documento | Versão / data |
|---|---|
| [Página de documentação técnica](https://www.gov.br/nfse/pt-br/biblioteca/documentacao-tecnica) | modificada em 16/12/2026 |
| Pacote XSD produção restrita | 20261208, ver [`resources/xsd/SOURCES.md`](../../resources/xsd/SOURCES.md) |
| [NT009](https://www.gov.br/nfse/pt-br/biblioteca/documentacao-tecnica/rtc/nt-009-se-cgnfse-v1-02.pdf/@@display-file/file) | v1.02, 23/10/2026 |
| [NT008 DANFSe](https://www.gov.br/nfse/pt-br/biblioteca/documentacao-tecnica/rtc/nt-008-se-cgnfse-danfse-20261215-v-1-03-01.pdf/@@display-file/file) | v1.03.01, 15/12/2026 |
| [Manual API Municípios (Emissor Público)](https://www.gov.br/nfse/pt-br/biblioteca/documentacao-tecnica/producao-restrita/prod-res-manual-municipios-emissor-publico-api-snnfse-v1-2-20261123.pdf/@@display-file/file) | v1.2, 23/11/2026 |
| [Manual API ADN Municípios](https://www.gov.br/nfse/pt-br/biblioteca/documentacao-tecnica/producao-restrita/prod-res-manual-municipios-apis-adn-snnfse-v2-1-20261123.pdf/@@display-file/file) | v2.1, 23/11/2026 |
| Documentação do Cloudflare R2 | [data location](https://developers.cloudflare.com/r2/reference/data-location/), [bucket locks](https://developers.cloudflare.com/r2/buckets/bucket-locks/), [conditional operations](https://developers.cloudflare.com/r2/api/s3/conditional-operations/), [S3 compatibility](https://developers.cloudflare.com/r2/platform/s3-compatibility/api/) |

## Não acessível sem certificado
- Swagger da Sefin Nacional (`sefin.producaorestrita.nfse.gov.br/SefinNacional/docs`): HTTP 403.
- Swagger do ADN para contribuintes e o manual de APIs do ADN para contribuintes: 401 ou sem resposta.

Os dois devem abrir com mTLS usando um certificado A1. Ficam para quando houver certificado de teste.
