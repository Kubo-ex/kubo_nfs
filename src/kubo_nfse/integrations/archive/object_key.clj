(ns kubo-nfse.integrations.archive.object-key)

(defn build
  "Nome do objeto, pelo hash do conteúdo cifrado: o mesmo nome sempre tem o mesmo conteúdo."
  [object-hash]
  (str "xml/" (subs object-hash 0 2) "/" (subs object-hash 2 4) "/" object-hash ".xml.gz.enc"))
