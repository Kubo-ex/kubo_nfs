(ns kubo-nfse.modules.events.commands.test-webhook
  (:require
   [kubo-nfse.modules.events.queries.get-webhook :as get-webhook]
   [kubo-nfse.platform.outbox.record :refer [record!]]
   [next.jdbc :as jdbc]))

(defn execute
  "Registra um evento `webhook.test`, entregue como qualquer outro."
  [{:keys [ds] :as deps} {:keys [api-client-id] :as input}]
  (let [{:keys [error]} (get-webhook/execute deps input)]
    (if error
      {:error error}
      {:ok {:id (jdbc/with-transaction [tx ds]
                  (record! tx {:api-client-id api-client-id :type "webhook.test" :payload {}}))}})))
