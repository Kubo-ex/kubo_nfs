(ns kubo-nfse.modules.events.commands.remove-webhook
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Para as entregas. Os eventos continuam no feed."
  [{:keys [ds]} {:keys [api-client-id]}]
  (if-let [[removed] (seq (query/run! ds {:delete-from :webhooks
                                          :where       [:= :api-client-id api-client-id]
                                          :returning   [:url]}))]
    {:ok removed}
    {:error {:code :webhook-not-found}}))
