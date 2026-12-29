(ns kubo-nfse.modules.events.commands.rotate-webhook-secret
  (:require
   [kubo-nfse.modules.events.db.new-secret :as new-secret]
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Troca o segredo. As próximas entregas, inclusive as pendentes, já usam o novo."
  [{:keys [ds upload-public-key]} {:keys [api-client-id]}]
  (let [{:keys [secret secret-enc]} (new-secret/generate upload-public-key api-client-id)]
    (if-let [[{:keys [url]}] (seq (query/run! ds {:update    :webhooks
                                                  :set       {:secret-enc secret-enc}
                                                  :where     [:= :api-client-id api-client-id]
                                                  :returning [:url]}))]
      {:ok {:url url :secret secret}}
      {:error {:code :webhook-not-found}})))
