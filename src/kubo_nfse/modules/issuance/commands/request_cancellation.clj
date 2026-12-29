(ns kubo-nfse.modules.issuance.commands.request-cancellation
  (:require
   [clojure.string :as str]
   [kubo-nfse.modules.certificates.queries.check-signing :as check-signing]
   [kubo-nfse.modules.issuance.db.change-status :refer [change-status!]]
   [kubo-nfse.modules.issuance.db.schedule :refer [schedule!]]
   [kubo-nfse.modules.issuance.queries.get-issuance :as get-issuance]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.validation :as validation]
   [kubo-nfse.shared.field :as field]
   [next.jdbc :as jdbc]))

(def ^:private Input
  [:map {:closed true}
   [:reason (field/one-of "issuance_error" "service_not_provided" "other")]
   [:description [:and
                  (field/text 255)
                  [:fn {:error/message "explique em pelo menos 15 caracteres"}
                   #(and (string? %) (<= 15 (count (str/trim %))))]]]])

(defn- save! [ds {:keys [id] :as issuance} {:keys [reason description]}]
  (jdbc/with-transaction [tx ds]
    (when (change-status! tx issuance :cancel-requested {:detail {:reason reason}})
      (query/run! tx {:insert-into :cancellations
                      :values      [{:id           (random-uuid)
                                     :issuance-id  id
                                     :reason       reason
                                     :description  description
                                     :requested-at [:now]}]})
      (schedule! tx "cancel_nfse" id))))

(defn execute
  "Pede o cancelamento de uma nota autorizada. Pedir de novo enquanto ele está em andamento, ou
  depois de cancelada, só devolve a situação atual."
  [{:keys [ds] :as deps} {:keys [cancellation] :as input}]
  (if-let [error (validation/error Input cancellation)]
    {:error error}
    (let [{{:keys [status taxpayer-id] :as issuance} :ok :as found} (get-issuance/execute deps input)]
      (cond
        (:error found)                               found
        (#{"cancel-requested" "canceled"} status)    found
        (not= "authorized" status)                   {:error {:code :issuance-not-authorized}}
        :else
        (let [signing (check-signing/execute deps {:taxpayer-id taxpayer-id})]
          (if (:error signing)
            signing
            (do (save! ds issuance cancellation)
                (get-issuance/execute deps input))))))))
