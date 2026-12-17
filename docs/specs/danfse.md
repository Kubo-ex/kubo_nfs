# DANFSe (PDF da nota)

Fonte: NT008 v1.03.01 (15/12/2026). 🟢

- A API de geração de DANFSe do ADN (`adn.nfse.gov.br/danfse`) foi **suspensa em 03/08/2026**. Quem precisa do PDF gera a partir do XML da NFS-e seguindo o leiaute da NT008.
- QR Code obrigatório, com lado mínimo de 1,52 cm, apontando para a consulta pública da nota.
- Em homologação o DANFSe deve trazer a marca "NFS-e SEM VALIDADE JURÍDICA".

## Impacto
- O DANFSe passa a ser **entrega nossa**: gerar PDF no JDK (sem serviço externo). Biblioteca a escolher: candidatas são Apache PDFBox (Apache-2.0) para o PDF e ZXing (Apache-2.0) para o QR Code.
- Gerar sob demanda a partir do XML guardado no R2; não guardar o PDF (pode ser recriado).
- Continua no Marco 3, mas sai da lista de "a confirmar".
