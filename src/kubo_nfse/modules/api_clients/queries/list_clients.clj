(ns kubo-nfse.modules.api-clients.queries.list-clients
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Todos os clientes, do mais antigo ao mais novo. A chave não aparece: só o hash é guardado."
  [{:keys [ds]} _input]
  {:ok {:clients (query/run! ds {:select   [:id :name :created-at :disabled-at]
                                 :from     [:api-clients]
                                 :order-by [:created-at :id]})}})
