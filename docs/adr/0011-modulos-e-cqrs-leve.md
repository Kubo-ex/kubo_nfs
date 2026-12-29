# ADR-0011: Módulos por assunto, CQRS leve e um caso de uso por arquivo

- **Status:** Accepted
- **Data:** 2026-12-29
- **Substitui:** [ADR-0002](0002-organizacao-do-codigo.md)

## Contexto
O ADR-0002 já previa domínio puro e comandos/consultas por arquivo, mas separava o código primeiro por tipo técnico (`domain/`, `adapters/`, `http/`, `jobs/`): mexer na emissão obrigaria a abrir pastas distantes. Ele também dizia que o comando orquestra os adaptadores **dentro de uma transação**, o que inclui chamar a Sefin com a transação aberta. O CEO quer arquivos com responsabilidade única, sem dogma, e CQRS leve.

O código é escrito por IA e revisado por uma pessoa, então as regras precisam ser verificáveis por máquina.

## Opções
1. **Manter o ADR-0002** — separação por tipo técnico.
2. **Módulos por assunto com CQRS leve** — tudo sobre emissão numa pasta; camadas dentro de cada módulo.
3. **CQRS completo com event sourcing** — modelos separados de escrita e leitura; complexidade sem ganho neste volume.

## Decisão
Opção 2.

```
src/kubo_nfse/
├── main.clj · cli.clj · system.clj · config.clj   # entrada e montagem
├── modules/<assunto>/
│   ├── domain/       # funções puras: sem banco, rede, disco ou relógio
│   ├── commands/     # mudam estado, um arquivo por caso de uso
│   ├── queries/      # só leem, um arquivo por caso de uso
│   ├── db/           # SQL usado por mais de um caso de uso do módulo
│   ├── routes.clj    # HTTP → comando ou consulta
│   └── jobs.clj      # job → comando
├── integrations/<sistema>/                # sefin, adn, r2
├── shared/                                # funções puras usadas pelo domínio de mais de um módulo (CPF/CNPJ)
└── platform/                              # banco, fila, HTTP, criptografia, XML: sem regra de negócio
```

Um módulo só tem as pastas de que precisa.

### Responsabilidade única
- Um arquivo tem **um motivo para mudar** e uma função pública. Funções auxiliares privadas podem ficar nele.
- Exceção: funções que só fazem sentido juntas (cifrar/decifrar, iniciar/parar, estados e transições).
- O SQL fica no caso de uso e só vai para `db/` quando outro caso de uso também precisar dele.

### CQRS leve
Um banco só, sem event sourcing e sem tabelas duplicadas para leitura.

| | Comando | Consulta |
|---|---|---|
| Faz | Muda estado e registra o evento | Só lê |
| Devolve | O mínimo (id, status) | Os dados prontos para a resposta |
| Não pode | Chamar outro comando (cria um job) | Gravar |

Contrato de todo comando e consulta: `(execute deps input)`, onde `deps` traz as dependências (`:ds`, clientes, relógio). Devolve `{:ok dados}` ou `{:error {:code …}}`. Erro esperado é dado; exceção é falha inesperada.

### Transações e chamadas externas
**Nenhuma chamada externa acontece com transação aberta.** O comando grava a intenção e confirma, chama o sistema externo e grava o resultado em outra transação. Uma queda entre os passos é recuperada pelo job, que consulta a situação antes de reenviar (ADR-0005).

### Dependências permitidas

| De | Pode usar |
|---|---|
| `domain` | `domain` do mesmo módulo, `shared` |
| `db` | `domain` e `db` do mesmo módulo, `shared`, `platform` |
| `commands` | `domain` e `db` do mesmo módulo, `queries` de qualquer módulo, `integrations`, `shared`, `platform` |
| `queries` | o mesmo que `commands` |
| `routes`, `jobs` | `commands` e `queries` do mesmo módulo, `platform` |
| `integrations/x` | a própria integração, `shared`, `platform` |
| `shared` | `shared` |
| `platform` | `platform` |
| `main`, `cli`, `system`, `config` | tudo |

`test/unit/kubo_nfse/architecture_test.clj` verifica esta tabela e que comandos e consultas só expõem `execute`. Mudar a tabela exige mudar este ADR.

### Mantido do ADR-0002
Dois processos a partir do mesmo código (`api` sem a chave mestra dos certificados, `worker` com ela), nenhuma camada genérica de "service", testes unitários sem banco e testes de integração com Postgres real e servidores falsos da Sefin/ADN.

### Emenda de 2026-12-29: `shared/`
A emissão precisa validar o CPF/CNPJ do tomador com a mesma regra do cadastro de contribuintes, e um domínio não pode usar o de outro módulo. `shared/` guarda essas regras: só funções puras, sem I/O, e só o que **dois ou mais** módulos já usam. Se crescer, é sinal de que falta um módulo.

## Consequências
- ➕ A lista de arquivos de um módulo conta o que ele faz.
- ➕ Lentidão ou queda da Sefin não prende conexões nem transações do banco.
- ➕ Violações de camada falham no CI, sem depender da revisão.
- ➖ Mais arquivos; fluxos longos passam por vários deles.
- ➖ O teste não detecta uma consulta que grava nem uma chamada externa dentro de transação: isso continua na revisão e nos testes de cada caso de uso.
