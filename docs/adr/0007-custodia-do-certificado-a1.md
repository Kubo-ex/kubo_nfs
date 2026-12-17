# ADR-0007: Custódia do certificado A1

- **Status:** Accepted
- **Data:** 2026-12-17
- **Origem:** decisão do produto Kubo (ADR-0009 e ADR-0012 do monorepo), adaptada para este serviço

## Contexto
Emitir NFS-e e capturar documentos no ADN exige o certificado A1 (.pfx + senha) do contribuinte, usado em mTLS e para assinar a DPS. Um vazamento permite emitir documentos fiscais em nome do contribuinte. O certificado nunca deve trafegar em claro entre serviços.

## Decisão
Criptografia de envelope no próprio serviço, sem KMS externo.
- Para cada certificado, uma **chave de dados** (DEK, 256 bits) aleatória cifra o .pfx e a senha com **AES-256-GCM** (nonce único; AAD com `taxpayer_id` e `key_id`).
- A DEK é cifrada pela **chave mestra** (KEK) e guardada no registro com o `key_id`.
- A KEK existe **só no processo `worker`**, carregada de credencial do sistema (`systemd-creds`, com TPM quando houver) ou de arquivo `0400` de usuário dedicado. Nunca no banco, no repositório ou no processo `api`.
- O certificado só existe em claro na memória do worker durante a operação; nunca em log, disco ou mensagem de erro.
- Permissões por certificado: `can_query` (captura) e `can_sign` (emissão), autorizadas separadamente pelo cliente de API.
- Todo uso gera linha em `certificate_usage` (só inserção): finalidade, referência, resultado, horário.
- Rotação da KEK por `key_id` com recifragem gradual via job; backup da KEK offline.
- Upload pelo processo `api`: o .pfx é cifrado com a **chave pública** de um par cuja chave privada só o worker tem, e o worker faz o envelope definitivo. Assim a API nunca precisa da KEK. 🟡 detalhar no 1º marco.
- Alerta (`certificate.expiring`) 30 e 7 dias antes do vencimento.

## Consequências
- ➕ Nenhuma dependência externa; vazamento do banco sozinho não expõe certificados.
- ➖ Segurança depende do endurecimento do host do worker.
- ➖ Perda da KEK exige reenvio dos certificados (incômodo, sem perda de documentos).
