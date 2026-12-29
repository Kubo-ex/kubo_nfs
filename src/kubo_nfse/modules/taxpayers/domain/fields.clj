(ns kubo-nfse.modules.taxpayers.domain.fields
  "Dados do contribuinte que podem mudar. Tamanhos e opções seguem o leiaute 1.02 da NFS-e
  (TCInfoPrestador, TCRegTrib)."
  (:require
   [clojure.string :as str]
   [kubo-nfse.shared.field :as field]))

(def schemas
  {:legal-name             (field/text 300)
   :municipality-code      field/municipality-code
   :municipal-registration (field/text 15)
   :simples-nacional       (field/one-of "not_opted" "mei" "me_epp")
   :special-tax-regime     (field/one-of "none" "cooperative" "estimate" "municipal_microenterprise" "notary"
                                         "self_employed" "professional_partnership" "other")})

(defn normalize
  "Remove espaços das pontas dos textos livres presentes em `fields`."
  [fields]
  (reduce (fn [fields field]
            (cond-> fields (string? (field fields)) (update field str/trim)))
          fields
          [:legal-name :municipal-registration]))
