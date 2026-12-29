(ns kubo-nfse.modules.events.queries.get-webhook
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Webhook do cliente e o resultado das últimas entregas. O segredo nunca é devolvido."
  [{:keys [ds]} {:keys [api-client-id]}]
  (if-let [[webhook] (seq (query/run! ds {:select [:url :created-at :last-delivered-at :last-failed-at :last-failure]
                                          :from   [:webhooks]
                                          :where  [:= :api-client-id api-client-id]}))]
    {:ok webhook}
    {:error {:code :webhook-not-found}}))
