(ns kubo-nfse.modules.events.queries.list-events
  (:require
   [kubo-nfse.modules.events.domain.event :as event]
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.validation :as validation]))

(def ^:private Input
  [:map {:closed true}
   [:after {:optional true} [:re {:error/message "use o next_cursor de uma resposta anterior"} #"\A[0-9]{1,18}\z"]]
   [:limit {:optional true} [:re {:error/message "número de 1 a 100"} #"\A([1-9][0-9]?|100)\z"]]])

(defn execute
  "Eventos do cliente depois do cursor, do mais antigo ao mais novo. `next-cursor` sempre vem: sem
  novidades, é o mesmo que foi enviado."
  [{:keys [ds]} {:keys [api-client-id page]}]
  (if-let [error (validation/error Input page)]
    {:error error}
    (let [after (parse-long (:after page "0"))
          limit (parse-long (:limit page "50"))
          rows  (query/run! ds {:select   [:id :event-id :type :payload :created-at]
                                :from     [:outbox-events]
                                :where    [:and [:= :api-client-id api-client-id] [:> :id after]]
                                :order-by [:id]
                                :limit    (inc limit)})
          shown (take limit rows)]
      {:ok {:events      (mapv #(event/build (update % :payload jsonb/decode)) shown)
            :next-cursor (str (:id (last shown) after))
            :has-more    (> (count rows) limit)}})))
