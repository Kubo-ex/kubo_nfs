(ns kubo-nfse.modules.taxpayers.domain.fields
  "Dados do contribuinte que podem mudar. Tamanhos e opções seguem o leiaute 1.02 da NFS-e
  (TCInfoPrestador, TCRegTrib)."
  (:require
   [clojure.string :as str]))

(defn- text [max-length]
  [:fn {:error/message (str "texto de 1 a " max-length " caracteres")}
   #(and (string? %) (not (str/blank? %)) (<= (count %) max-length))])

(defn- one-of [& values]
  (into [:enum {:error/message (str "use um destes valores: " (str/join ", " values))}] values))

(def schemas
  {:legal-name             (text 300)
   :municipality-code      [:re {:error/message "código IBGE com 7 dígitos"} #"^[0-9]{7}$"]
   :municipal-registration (text 15)
   :simples-nacional       (one-of "not_opted" "mei" "me_epp")
   :special-tax-regime     (one-of "none" "cooperative" "estimate" "municipal_microenterprise" "notary"
                                   "self_employed" "professional_partnership" "other")})

(defn normalize
  "Remove espaços das pontas dos textos livres presentes em `fields`."
  [fields]
  (reduce (fn [fields field]
            (cond-> fields (string? (field fields)) (update field str/trim)))
          fields
          [:legal-name :municipal-registration]))
