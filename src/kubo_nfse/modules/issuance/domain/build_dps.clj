(ns kubo-nfse.modules.issuance.domain.build-dps
  "Monta a DPS do leiaute 1.02 como árvore de elementos. A ordem dos elementos é a do XSD."
  (:require
   [clojure.string :as str]
   [kubo-nfse.modules.issuance.domain.dps-id :as dps-id]
   [kubo-nfse.shared.document :as document])
  (:import
   (java.math RoundingMode)
   (java.time OffsetDateTime)
   (java.time.format DateTimeFormatter)))

(defn- decimal
  "Duas casas fixas. Se for preciso arredondar, lança exceção: o valor deveria ter sido recusado antes."
  [value]
  (.toPlainString (.setScale (bigdec value) 2 RoundingMode/UNNECESSARY)))

(defn- text [value]
  (str/trim (str/replace value #"\r\n?" "\n")))

(defn- optional
  "Elemento só quando há valor."
  ([tag value] (optional tag value identity))
  ([tag value format-value] (when (some? value) [tag (format-value value)])))

(defn- group
  "Elemento só quando há algum filho."
  [tag & children]
  (when (some some? children)
    (into [tag] children)))

(defn- identification [normalized-document]
  [(case (document/kind normalized-document) "cpf" :CPF "cnpj" :CNPJ) normalized-document])

(defn- provider
  "Nome e endereço ficam de fora: quem emite é o próprio prestador, e a Sefin usa o cadastro dela."
  [{:keys [municipal-registration simples-nacional special-tax-regime] :as taxpayer} simples-apuration]
  [:prest
   (identification (:document taxpayer))
   (optional :IM municipal-registration text)
   [:regTrib
    [:opSimpNac ({"not_opted" "1" "mei" "2" "me_epp" "3"} simples-nacional)]
    (optional :regApTribSN ({"all_in_simples" "1" "iss_outside" "2" "all_outside" "3"} simples-apuration))
    [:regEspTrib ({"none" "0" "cooperative" "1" "estimate" "2" "municipal_microenterprise" "3" "notary" "4"
                   "self_employed" "5" "professional_partnership" "6" "other" "9"} special-tax-regime)]]])

(defn- address [{:keys [municipality-code postal-code street number complement district]}]
  [:end
   [:endNac [:cMun municipality-code] [:CEP postal-code]]
   [:xLgr (text street)]
   [:nro (text number)]
   (optional :xCpl complement text)
   [:xBairro (text district)]])

(defn- customer [{:keys [municipal-registration phone email] :as data}]
  [:toma
   (identification (document/normalize (:document data)))
   (optional :IM municipal-registration text)
   [:xNome (text (:name data))]
   (some-> (:address data) address)
   (optional :fone phone)
   (optional :email email text)])

(defn- service [{:keys [national-tax-code municipal-tax-code nbs-code description municipality-code]}]
  [:serv
   [:locPrest [:cLocPrestacao municipality-code]]
   [:cServ
    [:cTribNac national-tax-code]
    (optional :cTribMun municipal-tax-code)
    (optional :cNBS nbs-code)
    [:xDescServ (text description)]]])

(defn- iss [{:keys [taxation immunity withheld-by rate]}]
  [:tribMun
   [:tribISSQN ({"taxable" "1" "immune" "2" "not_subject" "4"} taxation)]
   (optional :tpImunidade ({"public_entities" "1" "religious" "2" "nonprofit" "3" "books" "4" "music" "5"}
                           immunity))
   [:tpRetISSQN (if withheld-by "2" "1")]
   (optional :pAliq rate decimal)])

(defn- approximate-taxes [{:keys [amounts percentages simples-percentage]}]
  [:totTrib
   (cond
     amounts            [:vTotTrib
                         [:vTotTribFed (decimal (:federal amounts))]
                         [:vTotTribEst (decimal (:state amounts))]
                         [:vTotTribMun (decimal (:municipal amounts))]]
     percentages        [:pTotTrib
                         [:pTotTribFed (decimal (:federal percentages))]
                         [:pTotTribEst (decimal (:state percentages))]
                         [:pTotTribMun (decimal (:municipal percentages))]]
     simples-percentage [:pTotTribSN (decimal simples-percentage)]
     :else              [:indTotTrib "0"])])

(defn- values [{:keys [amounts withholdings] :as request}]
  [:valores
   [:vServPrest [:vServ (decimal (:service amounts))]]
   (group :vDescCondIncond
          (optional :vDescIncond (:unconditional-discount amounts) decimal)
          (optional :vDescCond (:conditional-discount amounts) decimal))
   [:trib
    (iss (:iss request))
    (group :tribFed
           (optional :vRetCP (:social-security withholdings) decimal)
           (optional :vRetIRRF (:income-tax withholdings) decimal))
    (approximate-taxes (:approximate-taxes request))]])

(defn- ibs-cbs
  "`cIndOp` e `gIBSCBS` dependem do mesmo indicador da tabela de CST (NT 009, item 2.16): vão juntos."
  [{:keys [tax-situation tax-classification operation-code personal-use]}]
  [:IBSCBS
   (optional :indFinal personal-use #(if % "1" "0"))
   (optional :cIndOp operation-code)
   [:valores
    [:trib
     [:CST tax-situation]
     [:cClassTrib tax-classification]
     (when operation-code [:gIBSCBS])]]])

(def ^:private timestamp (DateTimeFormatter/ofPattern "yyyy-MM-dd'T'HH:mm:ssxxx"))

(defn build-dps
  "`emission`: {:environment :series :number :issued-at (OffsetDateTime) :application}. O pedido já deve ter
  passado por `request/Schema` e `fiscal-problems`."
  [taxpayer {:keys [environment series number issued-at application] :as emission} request]
  [:DPS {:versao "1.02"}
   [:infDPS {:Id (dps-id/build taxpayer emission)}
    [:tpAmb ({"production" "1" "homologation" "2"} environment)]
    [:dhEmi (.format ^OffsetDateTime issued-at timestamp)]
    [:verAplic application]
    [:serie (str series)]
    [:nDPS (str number)]
    [:dCompet (:competence-date request)]
    [:tpEmit "1"]
    [:finNFSe "0"]
    [:cLocEmi (:municipality-code taxpayer)]
    (provider taxpayer (:simples-apuration request))
    (some-> (:customer request) customer)
    [:indDest "0"]
    (service (:service request))
    (values request)
    (some-> (:ibs-cbs request) ibs-cbs)]])
