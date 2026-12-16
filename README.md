# kubo_nfse

Motor open source de NFS-e no **padrão nacional** (Sefin Nacional / Ambiente de Dados Nacional): captura de notas de serviços tomados e emissão de notas de serviços prestados, com suporte aos grupos de IBS/CBS da reforma tributária.

> Status: em planejamento. Ainda não há código.

## Escopo
- Captura de NFS-e pela API de distribuição do Ambiente de Dados Nacional (por NSU).
- Emissão: DPS no layout nacional, assinatura XML com certificado A1, envio, consulta, cancelamento, substituição e DANFSe.
- Fora do escopo: webservices próprios de prefeituras fora do padrão nacional.

## Regras do repositório
- Nenhum segredo, certificado ou XML real de contribuinte no repositório: apenas fixtures anonimizadas.

## Licença
[Apache License 2.0](LICENSE).
