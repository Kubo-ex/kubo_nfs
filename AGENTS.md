# Regras para agentes de IA (Claude, Codex e outros)

## Commits

Só faça commit ou push quando a pessoa pedir. Antes, leia `git diff --staged` e confirme que não há segredo, certificado, env file nem dado real de contribuinte.

### Um commit, uma mudança
- Cada commit tem um propósito e passa sozinho nos testes. Se a mensagem precisar de "e", provavelmente são dois commits.
- Adicione os arquivos pelo nome. Deixe de fora mudanças que você não fez e avise sobre elas.
- Código, testes e documentação da mesma mudança vão juntos.

### Mensagem
[Conventional Commits](https://www.conventionalcommits.org), **em inglês**:

```
<type>(<scope>)<!>: <summary>

<body>

<footers>
```

**Tipo**

| Tipo | Quando |
|---|---|
| `feat` | comportamento novo para quem usa ou integra |
| `fix` | correção de defeito |
| `refactor` | muda o código sem mudar o comportamento |
| `perf` | melhora de desempenho |
| `test` | só testes |
| `docs` | só documentação |
| `build` | dependências e empacotamento |
| `ci` | integração contínua |
| `chore` | manutenção que não cabe acima |

**Escopo:** opcional; o módulo ou a área afetada, em kebab-case (`taxpayers`, `queue`). Omita se a mudança atravessa vários.

**Resumo:** até 72 caracteres na linha toda, no imperativo (`add`, não `added`), minúsculo, sem ponto final. Diz o efeito, não o arquivo: `reject expired certificates`, não `update problem.clj`.

**Corpo:** linhas de até 72 caracteres. Explica o **porquê** e o que muda para quem usa; o diff já mostra o como. Cite o ADR relacionado. Obrigatório em `feat`, `fix`, `perf` e em qualquer mudança que quebre compatibilidade; dispensável quando o resumo já diz tudo.

**Quebra de compatibilidade:** `!` antes dos dois-pontos **e** um rodapé `BREAKING CHANGE:` com o que mudou e o que fazer.

**Rodapés:** `Refs: #123` ou `Closes #123` quando houver issue. Commits feitos por IA terminam com o `Co-Authored-By` da ferramenta usada.

### Exemplo

```
feat(api)!: choose the environment per request

One instance had to be run per environment, and each company and its
certificate had to be registered twice. The Kubo-Environment header now
selects it for each issuance or capture (ADR-0012).

BREAKING CHANGE: POST /v1/taxpayers no longer accepts "environment".
Send the Kubo-Environment header on issuance and capture instead.

Co-Authored-By: <ferramenta> <email>
```

Evite: `update files`, `fix bug`, `WIP`, `feat: several improvements`.

### Histórico
Não reescreva commits já enviados (`push --force`, `rebase`, `--amend`) sem autorização explícita.
