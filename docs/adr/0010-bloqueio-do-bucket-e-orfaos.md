# ADR-0010: Bloqueio do bucket no R2 e objetos órfãos aceitos

- **Status:** Accepted; a medição de órfãos deixou de ser necessária com a revisão do [ADR-0009](0009-xml-cifrado-no-cloudflare-r2.md) em 2026-12-29. O bloqueio e a ausência de `DELETE` continuam valendo.
- **Data:** 2026-12-17
- **Altera:** [ADR-0009](0009-xml-cifrado-no-cloudflare-r2.md) (jobs de manutenção, operações do cliente S3, proteção contra exclusão)

## Contexto
O ADR-0009 grava primeiro o XML no R2 e só depois a linha em `fiscal_documents`. Uma falha entre os dois passos deixa um **objeto órfão**: um arquivo no R2 sem registro no banco. O ADR previa um job que apaga órfãos com mais de 24 h.

O ADR-0009 também deixava em aberto o uso de **bucket lock** para impedir a exclusão de documentos, porque o R2 não tem versionamento (🟢 [specs/r2.md](../specs/r2.md)). Uma regra de lock vale para todo o prefixo: órfãos e documentos confirmados ficam no mesmo prefixo `xml/` (a chave é o SHA-256 do conteúdo), então o lock impede também apagar os órfãos.

Características de um órfão:
- está cifrado, e a DEK que o abriria nunca foi gravada: ninguém consegue lê-lo;
- costuma desaparecer sozinho: a operação é repetida, o mesmo XML gera a mesma chave de objeto, o `PUT` condicional devolve 412 e a linha é gravada apontando para o objeto que já existe; só sobra órfão quando a operação é abandonada de vez;
- é pequeno (XML comprimido, poucos KB).

## Opções
1. **Lock no prefixo `xml/` e aceitar órfãos.** Proteção forte contra exclusão; órfãos ficam até o fim do prazo.
2. **Sem lock; job apaga órfãos.** Proteção só pelas permissões do token. Um bug ou um token vazado pode apagar notas reais sem recuperação.
3. **Prefixo de espera sem lock (`pending/`), cópia para `xml/` após o commit.** Proteção forte e sem órfãos sob lock, ao custo de duas operações a mais por documento e mais um estado a tratar em falhas.

## Decisão
Opção 1.

- **Bucket lock por idade no prefixo `xml/`**, em cada bucket de ambiente, com retenção de **5 anos** (prazo de guarda fiscal). Em homologação o lock é opcional.
- **Órfãos não são apagados.** O job de órfãos passa a ser só de **medição**: lista objetos com mais de 24 h sem linha no banco, registra a contagem e alerta se passar de um limite (sinal de falha recorrente entre o `PUT` e o commit).
- O cliente S3 próprio **não implementa `DELETE`** no código de produção. Operações: `PUT` condicional, `GET`, `HEAD`, `LIST`.
- Pedidos de exclusão de dados pessoais (LGPD) não apagam XMLs dentro do prazo: a guarda é obrigação legal. Fora do prazo, o lock expira e a exclusão vira um procedimento manual documentado.

## Consequências
- ➕ Nenhum bug nosso nem token vazado consegue apagar ou sobrescrever uma nota fiscal durante o prazo de guarda.
- ➕ Código mais simples: sem `DELETE`, sem job destrutivo.
- ➖ Órfãos ocupam espaço por 5 anos. Custo desprezível no volume previsto; a métrica do job mostra se isso mudar.
- ➖ Um XML gravado por engano também fica 5 anos. Aceitável, porque continua cifrado e sem referência no banco.
- ➖ Trocar de provedor exige copiar os objetos (o lock impede mover, não ler).

## A validar
- 🟡 O prazo de guarda conta a partir de 1º de janeiro do ano seguinte à emissão, o que pode exigir até ~6 anos a partir da data do objeto. Confirmar com o contador e, se for o caso, aumentar a retenção (aumentar é sempre possível; o lock por idade conta da criação do objeto).
- 🟡 Prazo de guarda para documentos com IBS/CBS (reforma tributária) pode ser diferente.
- 🔴 Se um administrador da conta Cloudflare consegue remover a regra de lock: proteger o acesso à conta com 2FA e poucos administradores.
