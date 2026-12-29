(ns kubo-nfse.platform.queue.rescue
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.platform.db.query :as query]))

(defn rescue-abandoned!
  "Recupera jobs reservados há mais de `lock-timeout-ms`, sinal de que o worker caiu.
  Voltam para a fila, ou são encerrados se já gastaram todas as tentativas."
  [ds lock-timeout-ms]
  (let [exhausted? [:>= :attempts :max-attempts]
        jobs       (query/run! ds
                               {:update    :jobs
                                :set       {:state       [:case exhausted? "dead" :else "available"]
                                            :finished-at [:case exhausted? [:now] :else nil]
                                            :run-at      [:now]
                                            :locked-at   nil
                                            :locked-by   nil
                                            :last-error  "Worker interrompido durante a execução"}
                                :where     [:and
                                            [:= :state [:inline "running"]]
                                            [:< :locked-at [:- [:now] [:* lock-timeout-ms [:raw "interval '1 millisecond'"]]]]]
                                :returning [:id :kind :state]})]
    (doseq [{:keys [id kind state]} jobs]
      (log/warn "Job abandonado" id kind "->" state))
    jobs))
