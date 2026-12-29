(ns kubo-nfse.modules.events.domain.secret-context)

(defn build
  "Contexto autenticado: o segredo cifrado só abre para o cliente a que pertence."
  [api-client-id]
  (str "kubo_nfse:webhook:v1:" api-client-id))
