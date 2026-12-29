# ADR-0007: Custódia do certificado A1

- **Status:** Accepted
- **Data:** 2026-12-17 · **Atualizado:** 2026-12-29 (conferência no worker, apagamento ao revogar, cofre, env files)
- **Origem:** decisão do produto Kubo (ADR-0009 e ADR-0012 do monorepo), adaptada para este serviço

## Contexto
Emitir NFS-e e capturar documentos no ADN exige o certificado A1 (.pfx + senha) do contribuinte, usado em mTLS e para assinar a DPS. Um vazamento permite emitir documentos fiscais em nome do contribuinte. O certificado nunca deve trafegar em claro entre serviços.

## Decisão
Criptografia de envelope no próprio serviço, sem KMS externo.

### Chaves
| Chave | Para quê | Quem tem |
|---|---|---|
| Mestra (KEK), AES-256 | cifra as chaves de dados | só o `worker` |
| De dados (DEK), AES-256, uma por certificado | cifra o .pfx e a senha | no banco, cifrada pela KEK |
| Par de envio, RSA-3072 | leva o certificado da `api` ao `worker` | `api` só a pública; `worker` a privada |

- Tudo com **AES-256-GCM** e nonce único. O contexto autenticado inclui o certificado, a KEK e o campo: um conteúdo copiado para outro registro não abre.
- `CERTIFICATE_KEKS` aceita várias chaves (`id:chave,id:chave`): a primeira cifra, as outras só abrem. A recifragem gradual por job fica para depois; até lá, a chave antiga continua na lista.
- `generate-keys` cria as chaves e nunca sobrescreve. **Backup de `.env.worker` offline, em dois lugares.**

### De onde vêm as chaves
- `make env` cria `.env.api` e `.env.worker`, legíveis só pelo dono. O Makefile entrega a cada processo só o arquivo dele.
- A `api` **se recusa a iniciar** se receber a KEK ou a chave privada.
- Em produção, `NOME_FILE` aponta para um arquivo com o valor: `systemd-creds` (com TPM quando houver) ou arquivo `0400` de usuário dedicado. Assim a chave não fica no ambiente do processo.

### Envio e conferência
1. A `api` cifra o .pfx e a senha com a chave pública assim que recebe, grava como `pending` e responde `202`.
2. Um job do `worker` abre o envio e confere: a senha abre o arquivo, há uma única chave privada, está na validade e pertence ao contribuinte.
3. Aprovado: vai para o cofre, vira `active` e substitui o anterior. Recusado: `rejected`, com o motivo. Nos dois casos o envio é apagado e o cliente recebe `certificate.activated` ou `certificate.rejected`.

O certificado anterior continua valendo até o novo ser aprovado. **Titular:** para CNPJ, basta a mesma raiz (8 primeiras posições), porque filiais usam o certificado da matriz; se a Sefin aceita isso é 🟡. Não verificamos se a emissora é ICP-Brasil: um certificado falso não funciona na Sefin.

### Cofre e auditoria
- `integrations/vault/` é o único código que lê ou grava `certificate_secrets`. `open!` é a única forma de obter um certificado em claro.
- Permissões `can_query` (captura) e `can_sign` (emissão), conferidas pelo cofre a cada uso.
- Todo uso é gravado em `certificate_usage` **antes** de o certificado ser entregue: sem registro, sem certificado. Um gatilho no banco impede alterar ou apagar o histórico.
- O certificado em claro só existe na memória durante a operação; nunca em log, disco ou mensagem de erro.

### Revogação
`DELETE` tem efeito imediato e apaga o conteúdo cifrado; metadados e histórico de uso permanecem. Cópias em backups do banco só somem quando eles expiram, e continuam cifradas.

### Alerta
`certificate.expiring` 30 e 7 dias antes do vencimento (Marco 3).

## O que um vazamento expõe
| Vazou | Certificados expostos |
|---|---|
| Banco ou backup | nenhum |
| Processo `api` | só os enviados durante a invasão |
| Processo `worker` ou administrador do servidor | todos |

Com `api` e `worker` no mesmo servidor, quem vira administrador alcança os dois. É aceitável em homologação; **antes de guardar certificados de clientes reais, separar os servidores.**

## Consequências
- ➕ Nenhuma dependência externa; vazamento do banco sozinho não expõe certificados.
- ➖ Segurança depende do endurecimento do host do worker.
- ➖ Perda da KEK exige reenvio dos certificados (incômodo, sem perda de documentos).
- ➖ A senha chega como texto no JSON e fica na memória da `api` até o coletor de lixo agir: a JVM não permite apagá-la na hora.
