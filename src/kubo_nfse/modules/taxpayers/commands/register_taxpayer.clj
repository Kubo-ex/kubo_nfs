(ns kubo-nfse.modules.taxpayers.commands.register-taxpayer
  (:require
   [kubo-nfse.modules.taxpayers.domain.document :as document]
   [kubo-nfse.modules.taxpayers.domain.fields :as fields]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.validation :as validation]))

(def ^:private Input
  [:map {:closed true}
   [:document [:fn {:error/message "CPF ou CNPJ inválido"}
               #(and (string? %) (document/kind (document/normalize %)))]]
   [:legal-name (:legal-name fields/schemas)]
   [:municipality-code (:municipality-code fields/schemas)]
   [:municipal-registration {:optional true} (:municipal-registration fields/schemas)]
   [:simples-nacional (:simples-nacional fields/schemas)]
   [:special-tax-regime {:optional true} (:special-tax-regime fields/schemas)]
   [:environment [:enum {:error/message "use um destes valores: homologation, production"}
                  "homologation" "production"]]])

(defn- insert! [ds api-client-id input]
  (let [document (document/normalize (:document input))]
    (-> (query/run! ds {:insert-into :taxpayers
                        :values      [(merge {:special-tax-regime "none"}
                                             (fields/normalize input)
                                             {:id            (random-uuid)
                                              :api-client-id api-client-id
                                              :document      document
                                              :document-type (document/kind document)})]
                        :on-conflict [:api-client-id :document :environment]
                        :do-nothing  true
                        :returning   [:id]})
        first)))

(defn execute
  "Cadastra um contribuinte para o cliente de API. Uma instância de homologação não aceita
  contribuintes de produção."
  [{:keys [ds environment]} {:keys [api-client-id taxpayer]}]
  (if-let [error (validation/error Input taxpayer)]
    {:error error}
    (if (and (= "production" (:environment taxpayer)) (not= "production" environment))
      {:error {:code :environment-not-allowed}}
      (if-let [created (insert! ds api-client-id taxpayer)]
        {:ok created}
        {:error {:code :taxpayer-already-exists}}))))
