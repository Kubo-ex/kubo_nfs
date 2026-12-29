(ns kubo-nfse.modules.issuance.queries.get-issuance
  (:require
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Emissão do cliente de API. A de outro cliente é tratada como inexistente."
  [{:keys [ds]} {:keys [api-client-id issuance-id]}]
  (if-let [[issuance] (seq (query/run! ds {:select [:id :taxpayer-id :environment :status :series :number :dps-id
                                                    :access-key :nfse-number :rejection :failure-reason
                                                    :issued-at :authorized-at :created-at]
                                           :from   [:issuances]
                                           :where  [:and
                                                    [:= :id issuance-id]
                                                    [:= :api-client-id api-client-id]]}))]
    {:ok (update issuance :rejection #(some-> % jsonb/decode))}
    {:error {:code :issuance-not-found}}))
