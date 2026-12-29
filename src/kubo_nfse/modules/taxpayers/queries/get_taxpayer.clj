(ns kubo-nfse.modules.taxpayers.queries.get-taxpayer
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Contribuinte do cliente de API. O de outro cliente é tratado como inexistente."
  [{:keys [ds]} {:keys [api-client-id taxpayer-id]}]
  (if-let [[taxpayer] (seq (query/run! ds {:select [:id :document :document-type :legal-name
                                                    :municipality-code :municipal-registration
                                                    :simples-nacional :special-tax-regime
                                                    :environment :created-at]
                                           :from   [:taxpayers]
                                           :where  [:and
                                                    [:= :id taxpayer-id]
                                                    [:= :api-client-id api-client-id]]}))]
    {:ok taxpayer}
    {:error {:code :taxpayer-not-found}}))
