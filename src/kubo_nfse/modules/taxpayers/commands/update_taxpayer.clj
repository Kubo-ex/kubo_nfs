(ns kubo-nfse.modules.taxpayers.commands.update-taxpayer
  (:require
   [kubo-nfse.modules.taxpayers.domain.fields :as fields]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.validation :as validation]))

(def ^:private Changes
  [:and
   [:map {:closed true}
    [:legal-name {:optional true} (:legal-name fields/schemas)]
    [:municipality-code {:optional true} (:municipality-code fields/schemas)]
    [:municipal-registration {:optional true} [:maybe (:municipal-registration fields/schemas)]]
    [:simples-nacional {:optional true} (:simples-nacional fields/schemas)]
    [:special-tax-regime {:optional true} (:special-tax-regime fields/schemas)]]
   [:fn {:error/message "informe ao menos um campo"} seq]])

(defn execute
  "Altera os dados informados e mantém os demais. Documento e ambiente identificam o
  contribuinte e não mudam. `municipal-registration` nil remove a inscrição."
  [{:keys [ds]} {:keys [api-client-id taxpayer-id changes]}]
  (if-let [error (validation/error Changes changes)]
    {:error error}
    (if-let [[updated] (seq (query/run! ds {:update    :taxpayers
                                            :set       (fields/normalize changes)
                                            :where     [:and
                                                        [:= :id taxpayer-id]
                                                        [:= :api-client-id api-client-id]]
                                            :returning [:id]}))]
      {:ok updated}
      {:error {:code :taxpayer-not-found}})))
