(ns kubo-nfse.modules.api-clients.commands.disable-client
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Bloqueia o acesso de um cliente. Os dados dele são mantidos."
  [{:keys [ds]} {:keys [api-client-id]}]
  (if (seq (query/run! ds {:update    :api-clients
                           :set       {:disabled-at [:now]}
                           :where     [:and [:= :id api-client-id] [:= :disabled-at nil]]
                           :returning [:id]}))
    {:ok {:id api-client-id}}
    {:error {:code :api-client-not-found}}))
