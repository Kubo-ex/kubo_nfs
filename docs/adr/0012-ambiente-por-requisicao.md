# ADR-0012: Ambiente escolhido em cada requisição

- **Status:** Accepted
- **Data:** 2026-12-29
- **Altera:** [ADR-0003](0003-modelo-de-dados.md) (contribuintes separados por ambiente) e [ADR-0006](0006-contrato-de-integracao.md) (novo cabeçalho)

## Contexto
O ambiente (homologação/produção restrita ou produção) era fixo por instância, em `KUBO_NFSE_ENVIRONMENT`, e fazia parte do cadastro do contribuinte. Para usar os dois era preciso rodar duas instâncias, cadastrar a empresa duas vezes e enviar o certificado duas vezes. O CEO quer que a requisição defina o ambiente.

## Opções
1. **Instância por ambiente** — isolamento forte, operação em dobro.
2. **Cabeçalho, com contribuinte separado por ambiente** — uma instância, mas cadastro e certificado em dobro.
3. **Cabeçalho, com contribuinte único** — o ambiente é um dado da emissão.

## Decisão
Opção 3. O cabeçalho **`Kubo-Environment: homologation | production`** define o ambiente.

- **Obrigatório** nas rotas cujo resultado depende dele: emitir e disparar captura. Ausente ou desconhecido: `400 invalid_environment`. Não há padrão: supor homologação faria o cliente acreditar que emitiu uma nota válida; supor produção emitiria uma de verdade.
- Contribuintes e certificados são únicos e servem aos dois ambientes; suas rotas não usam o cabeçalho.
- Cada emissão grava o seu ambiente. Consultar, cancelar e substituir usam o ambiente gravado, nunca o cabeçalho.
- São separados por ambiente: numeração da DPS, `Idempotency-Key`, cursor de captura, documentos e bucket no R2.
- Todo evento de emissão ou captura traz o campo `environment`.

## Consequências
- ➕ Uma instância, um cadastro e um certificado para os dois ambientes.
- ➕ A mesma integração vai para produção trocando um cabeçalho.
- ➖ Some a barreira que impedia uma instância de desenvolvimento de emitir em produção: agora um cabeçalho errado, com um certificado real, gera um documento fiscal válido. Uma liberação de produção por cliente de API foi oferecida e **recusada pelo CEO** em 2026-12-29: só o cabeçalho decide. Quem integra é responsável por enviá-lo certo.
- ➖ Todo código que fala com a Sefin ou o ADN recebe o ambiente de forma explícita.
