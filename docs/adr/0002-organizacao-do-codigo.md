# ADR-0002: Organização do código — domínio puro, comandos e consultas por arquivo

- **Status:** Superseded by [ADR-0011](0011-modulos-e-cqrs-leve.md)
- **Data:** 2026-12-17

## Contexto
O código será escrito por agentes de IA e revisado por uma pessoa. A organização precisa deixar óbvio onde cada coisa mora, isolar regras fiscais (que mudam com notas técnicas) de I/O, e facilitar testes.

## Opções
1. **Camadas clássicas (controller → service → repository)** — familiar, mas "services" tendem a virar depósitos de lógica misturada com I/O.
2. **Domínio puro + comandos/consultas por arquivo + adaptadores** — cada caso de uso é um arquivo; regras fiscais são funções puras.

## Decisão
Opção 2.

- `domain/` — **somente funções puras**: montar e validar a DPS, gerar o ID da DPS, máquina de estados da emissão, regras e tabelas tributárias versionadas por vigência. Nenhum acesso a banco, rede, disco ou relógio (o horário entra como argumento).
- `<contexto>/commands/*.clj` — um arquivo por caso de uso que altera estado (ex.: `issue.clj`, `cancel.clj`). Orquestra domínio + adaptadores dentro de uma transação.
- `<contexto>/queries/*.clj` — um arquivo por leitura.
- `adapters/` — tudo que fala com o mundo: `sefin.clj`, `adn.clj`, `xml/`, `mtls.clj`, armazenamento de XML.
- `http/` — rotas, autenticação e conversão entre o contrato `/v1` e os comandos/consultas. Sem regra de negócio.
- `jobs/` e `outbox/` — fila e entrega de eventos (ADR-0005).
- **Sem camada genérica de "service".**

**Dois processos a partir do mesmo código:**
- `api` — recebe requisições, grava no banco e enfileira jobs. **Não** tem a chave mestra dos certificados.
- `worker` — executa jobs (assinar, enviar à Sefin, capturar no ADN, entregar webhooks). É o único que carrega a chave mestra (ADR-0007).

**Testes:** `test/domain` sem banco (rápidos); `test/integration` com Postgres real e servidores HTTP falsos da Sefin/ADN; `test/fixtures` só com XML anonimizado.

## Consequências
- ➕ Regras fiscais testáveis isoladamente e fáceis de atualizar quando o layout mudar.
- ➕ Revisão de PR por arquivo de caso de uso.
- ➖ Mais arquivos pequenos; exige disciplina para não colocar I/O em `domain/`.
