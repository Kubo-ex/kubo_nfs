(ns kubo-nfse.platform.queue.finish
  "Encerramento de uma tentativa: sucesso ou falha.

  Só quem ainda detém a reserva encerra o job: `locked_by` e `attempts` precisam ser os da
  reserva. Um worker lento, cujo job já voltou para a fila, não altera a tentativa de outro."
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn- held-by [{:keys [id attempts locked-by]}]
  [:and
   [:= :id id]
   [:= :state "running"]
   [:= :attempts attempts]
   [:= :locked-by locked-by]])

(defn- update-held! [ds job changes]
  (some? (seq (query/run! ds {:update    :jobs
                              :set       (merge {:locked-at nil :locked-by nil} changes)
                              :where     (held-by job)
                              :returning [:id]}))))

(defn succeed!
  "Devolve false se a reserva já não era deste worker."
  [ds job]
  (update-held! ds job {:state "done" :last-error nil :finished-at [:now]}))

(defn retry!
  "Devolve o job à fila após `delay-ms`."
  [ds job error-message delay-ms]
  (update-held! ds job {:state      "available"
                        :last-error error-message
                        :run-at     [:+ [:now] [:* delay-ms [:raw "interval '1 millisecond'"]]]}))

(defn bury!
  "Encerra o job sem nova tentativa."
  [ds job error-message]
  (update-held! ds job {:state "dead" :last-error error-message :finished-at [:now]}))
