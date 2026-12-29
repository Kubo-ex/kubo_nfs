(ns kubo-nfse.modules.certificates.queries.check-signing
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "O contribuinte tem um certificado válido que pode assinar? {:ok true} ou {:error …}."
  [{:keys [ds]} {:keys [taxpayer-id]}]
  (if (seq (query/run! ds {:select [:id]
                           :from   [:certificates]
                           :where  [:and
                                    [:= :taxpayer-id taxpayer-id]
                                    [:= :status "active"]
                                    :can-sign
                                    [:> :not-after [:now]]]}))
    {:ok true}
    {:error {:code :no-signing-certificate}}))
