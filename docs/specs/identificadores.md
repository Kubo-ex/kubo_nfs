# Identificadores

Fonte: `resources/xsd/1.02/tiposSimples_v1.02.xsd` (pacote 20261208) e NT009 v1.02 item 2.17.

## CNPJ alfanumérico 🟢
- `TSCNPJ`: `[0-9A-Z]{14}`. `TSCPF`: `[0-9]{11}`.
- Consequência: `taxpayers.document` guarda texto em maiúsculas, não "só dígitos". A validação do DV do CNPJ precisa do algoritmo alfanumérico da Receita.

## ID da DPS (`TSIdDPS`) 🟢
45 posições: `"DPS"` + município IBGE (7) + tipo de inscrição (1) + inscrição federal (14) + série (5) + número (15).

```
DPS[0-9]{7}(1[0-9]{14}|2[0-9A-Z]{14})[0-9]{20}
```
- Tipo `1` = CPF, completado com `000` à esquerda; tipo `2` = CNPJ (aceita letras).
- Série e número só dígitos, com zeros à esquerda.
- Sem dígito verificador.

## Chave de acesso da NFS-e (`TSChaveNFSe`) 🟢
50 posições:

| Parte | Tamanho | Conteúdo |
|---|---|---|
| Município | 7 | dígitos |
| Ambiente gerador | 1 | dígito |
| Tipo de inscrição | 1 | dígito |
| Inscrição federal | 14 | `[0-9A-Z]` |
| Número da NFS-e | 13 | dígitos |
| Ano e mês de emissão | 4 | `AAMM` |
| Série da DPS | 5 | dígitos |
| Código aleatório | 4 | `[0-9A-Z]` |
| DV | 1 | módulo 11 |

```
[0-9]{9}[0-9A-Z]{14}[0-9]{22}[0-9A-Z]{4}[0-9]
```
- O ID do elemento `infNFSe` é `"NFS"` + chave (53 posições).
- A chave é **gerada pela Sefin**; nós só a guardamos e validamos o formato.
- 🟡 DV com letras: o XSD diz que o módulo 11 continua válido "por meio de sua representação numérica", sem dizer qual. Provavelmente a mesma do CNPJ alfanumérico (código ASCII − 48). Só precisamos disso se formos validar o DV; não é necessário para emitir.

## IDs de eventos 🟢
| Tipo | Formato | Tamanho |
|---|---|---|
| Pedido de registro (`TSIdPedRegEvt`) | `"PRE"` + chave (50) + código do evento (6, ex.: `101101`) | 59. O texto do XSD cita também o nº do pedido, mas o padrão só comporta 6 dígitos depois da chave; vale o padrão 🟡 |
| Evento registrado (`TSIdEvento`) | `"EVT"` + chave (50) + código do evento (6) + nº do pedido (3) | 62 |

## Impacto no modelo de dados
- `taxpayers.document`: `text`, `CHECK (document ~ '^[0-9A-Z]{11}$|^[0-9A-Z]{14}$')`.
- `issuances.dps_id char(45)` e `access_key char(50)` continuam, agora sabendo que a chave tem letras.
- `issuances.series`: 5 dígitos (`char(5)` ou `int` formatado na montagem).
