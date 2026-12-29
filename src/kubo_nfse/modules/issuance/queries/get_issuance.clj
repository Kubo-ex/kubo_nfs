(ns kubo-nfse.modules.issuance.queries.get-issuance
  (:require
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]))

(defn- decode-rejection [row]
  (update row :rejection #(some-> % jsonb/decode)))

(defn- last-cancellation [ds issuance-id]
  (some-> (first (query/run! ds {:select   [:status :reason :description :rejection :failure-reason
                                            :requested-at :finished-at]
                                 :from     [:cancellations]
                                 :where    [:= :issuance-id issuance-id]
                                 :order-by [[:requested-at :desc]]
                                 :limit    1}))
          decode-rejection))

(defn execute
  "Emissão do cliente de API, com o último pedido de cancelamento. A de outro cliente é tratada como
  inexistente."
  [{:keys [ds]} {:keys [api-client-id issuance-id]}]
  (if-let [[issuance] (seq (query/run! ds {:select [:id :taxpayer-id :environment :status :series :number :dps-id
                                                    :access-key :nfse-number :rejection :failure-reason
                                                    :issued-at :authorized-at :created-at]
                                           :from   [:issuances]
                                           :where  [:and
                                                    [:= :id issuance-id]
                                                    [:= :api-client-id api-client-id]]}))]
    {:ok (assoc (decode-rejection issuance) :cancellation (last-cancellation ds issuance-id))}
    {:error {:code :issuance-not-found}}))
