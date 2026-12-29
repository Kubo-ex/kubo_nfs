(ns kubo-nfse.integrations.vault.context)

(defn build
  "Contexto autenticado de cada campo: um texto cifrado não abre em outro certificado nem em outro campo."
  [certificate-id key-id field]
  (str "kubo_nfse:certificate:v1:" certificate-id ":" key-id ":" field))
