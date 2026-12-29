(ns kubo-nfse.integrations.archive.context)

(defn build
  "Contexto autenticado: um conteúdo cifrado só abre no registro, no contribuinte e com o XML de origem."
  [{:keys [id taxpayer-id xml-hash key-id]} field]
  (str "kubo_nfse:xml:v1:" id ":" taxpayer-id ":" xml-hash ":" key-id ":" field))
