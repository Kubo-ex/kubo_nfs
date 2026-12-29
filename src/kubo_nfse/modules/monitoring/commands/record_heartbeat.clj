(ns kubo-nfse.modules.monitoring.commands.record-heartbeat
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Atualiza o sinal de vida de um worker já registrado."
  [{:keys [ds]} {:keys [worker-id]}]
  (if (seq (query/run! ds {:update    :worker-heartbeats
                           :set       {:last-seen-at [:now]}
                           :where     [:= :worker-id worker-id]
                           :returning [:worker-id]}))
    {:ok {:worker-id worker-id}}
    {:error {:code :worker-not-registered}}))
