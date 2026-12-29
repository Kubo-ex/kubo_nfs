(ns kubo-nfse.modules.monitoring.jobs
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.modules.monitoring.commands.record-heartbeat :as record-heartbeat]
   [kubo-nfse.modules.monitoring.commands.register-worker :as register-worker]
   [kubo-nfse.platform.scheduler :as scheduler]))

(defn start-heartbeat!
  "Registra o worker e agenda os sinais de vida. Devolve o agendador, para ser parado depois."
  [deps {:keys [id heartbeat-interval-ms]}]
  (register-worker/execute deps {:worker-id id})
  (scheduler/start! "sinal de vida do worker" heartbeat-interval-ms
                    (fn []
                      (when-let [error (:error (record-heartbeat/execute deps {:worker-id id}))]
                        (log/error "Sinal de vida não gravado:" (:code error))))))
