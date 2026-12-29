(ns kubo-nfse.modules.taxpayers.commands.register-taxpayer
  (:require
   [clojure.string :as str]
   [kubo-nfse.modules.taxpayers.domain.document :as document]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.validation :as validation]))

(defn- text [max-length]
  [:fn {:error/message (str "texto de 1 a " max-length " caracteres")}
   #(and (string? %) (not (str/blank? %)) (<= (count %) max-length))])

(defn- one-of [& values]
  (into [:enum {:error/message (str "use um destes valores: " (str/join ", " values))}] values))

(def ^:private Input
  "Tamanhos e opções seguem o leiaute 1.02 da NFS-e (TCInfoPrestador, TCRegTrib)."
  [:map {:closed true}
   [:document [:fn {:error/message "CPF ou CNPJ inválido"}
               #(and (string? %) (document/kind (document/normalize %)))]]
   [:legal-name (text 300)]
   [:municipality-code [:re {:error/message "código IBGE com 7 dígitos"} #"^[0-9]{7}$"]]
   [:municipal-registration {:optional true} (text 15)]
   [:simples-nacional (one-of "not_opted" "mei" "me_epp")]
   [:special-tax-regime {:optional true}
    (one-of "none" "cooperative" "estimate" "municipal_microenterprise" "notary"
            "self_employed" "professional_partnership" "other")]
   [:environment (one-of "homologation" "production")]])

(defn- insert! [ds api-client-id input]
  (let [document (document/normalize (:document input))]
    (-> (query/run! ds {:insert-into :taxpayers
                        :values      [{:id                     (random-uuid)
                                       :api-client-id          api-client-id
                                       :document               document
                                       :document-type          (document/kind document)
                                       :legal-name             (str/trim (:legal-name input))
                                       :municipality-code      (:municipality-code input)
                                       :municipal-registration (some-> (:municipal-registration input) str/trim)
                                       :simples-nacional       (:simples-nacional input)
                                       :special-tax-regime     (:special-tax-regime input "none")
                                       :environment            (:environment input)}]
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
