(ns kubo-nfse.modules.certificates.domain.upload-context)

(defn build
  "Contexto autenticado do envio: o conteúdo só abre no registro para o qual foi cifrado."
  [certificate-id]
  (str "kubo_nfse:upload:v1:" certificate-id))
