(ns kubo-nfse.modules.monitoring.commands.register-worker
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Marca o início de um worker."
  [{:keys [ds]} {:keys [worker-id]}]
  (query/run! ds {:insert-into   :worker-heartbeats
                  :values        [{:worker-id    worker-id
                                   :started-at   [:now]
                                   :last-seen-at [:now]}]
                  :on-conflict   [:worker-id]
                  :do-update-set [:started-at :last-seen-at]})
  {:ok {:worker-id worker-id}})
