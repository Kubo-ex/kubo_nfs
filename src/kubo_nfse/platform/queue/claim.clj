(ns kubo-nfse.platform.queue.claim
  (:require
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]))

(defn claim!
  "Reserva até `limit` jobs prontos dos tipos em `kinds`. `SKIP LOCKED` garante que dois
  workers nunca reservem o mesmo job. Tipos sem tratador ficam na fila."
  [ds {:keys [queue kinds worker-id limit]}]
  (if (empty? kinds)
    []
    (->> (query/run! ds
                     {:update    :jobs
                      :set       {:state     "running"
                                  :attempts  [:+ :attempts 1]
                                  :locked-at [:now]
                                  :locked-by worker-id}
                      :where     [:in :id {:select   [:id]
                                           :from     [:jobs]
                                           :where    [:and
                                                      [:= :state [:inline "available"]]
                                                      [:= :queue queue]
                                                      [:in :kind kinds]
                                                      [:<= :run-at [:now]]]
                                           :order-by [:run-at :id]
                                           :limit    limit
                                           :for      [:update :skip-locked]}]
                      :returning [:id :queue :kind :payload :attempts :max-attempts :locked-by]})
         (sort-by :id)
         (mapv #(update % :payload jsonb/decode)))))
