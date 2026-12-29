(ns kubo-nfse.modules.issuance.domain.request
  "Pedido de emissão: formato aceito. Campos e tamanhos seguem o leiaute 1.02; um campo que ainda
  não sabemos emitir é recusado, nunca ignorado."
  (:require
   [kubo-nfse.shared.field :as field])
  (:import
   (java.time LocalDate)
   (java.time.format DateTimeParseException)))

(defn- date? [value]
  (and (string? value)
       (re-matches #"20[0-9]{2}-[0-9]{2}-[0-9]{2}" value)
       (try (some? (LocalDate/parse value)) (catch DateTimeParseException _ false))))

(defn- decimal?*
  "Número exato com até 2 casas. Ponto flutuante binário é recusado: ele já perdeu precisão."
  [value]
  (and (or (int? value) (decimal? value))
       (<= (.scale (.stripTrailingZeros (bigdec value))) 2)))

(defn- number-between [low high message]
  [:fn {:error/message message}
   #(and (decimal?* %) (<= low % high))])

(def ^:private amount
  (number-between 0.01M 9999999999999.99M "valor maior que zero, com até 2 casas decimais"))

(def ^:private amount-or-zero
  (number-between 0M 9999999999999.99M "valor a partir de zero, com até 2 casas decimais"))

(def ^:private percentage
  (number-between 0M 99.99M "percentual de 0 a 99,99, com até 2 casas decimais"))

(def ^:private Address
  [:map {:closed true}
   [:municipality-code field/municipality-code]
   [:postal-code (field/digits 8)]
   [:street (field/text 255)]
   [:number (field/text 60)]
   [:complement {:optional true} (field/text 156)]
   [:district (field/text 60)]])

(def ^:private Customer
  [:map {:closed true}
   [:document field/cpf-or-cnpj]
   [:name (field/text 300)]
   [:municipal-registration {:optional true} (field/text 15)]
   [:address {:optional true} Address]
   [:phone {:optional true} [:re {:error/message "de 6 a 20 dígitos"} #"\A[0-9]{6,20}\z"]]
   [:email {:optional true} (field/text 80)]])

(def ^:private Service
  [:map {:closed true}
   [:national-tax-code (field/digits 6)]
   [:municipal-tax-code {:optional true} (field/digits 3)]
   [:nbs-code {:optional true} (field/digits 9)]
   [:description (field/text 2000)]
   [:municipality-code field/municipality-code]])

(def ^:private Iss
  [:map {:closed true}
   [:taxation (field/one-of "taxable" "immune" "not_subject")]
   [:immunity {:optional true}
    (field/one-of "public_entities" "religious" "nonprofit" "books" "music")]
   [:withheld-by {:optional true} (field/one-of "customer")]
   [:rate {:optional true} (number-between 0M 5M "percentual de 0 a 5, com até 2 casas decimais")]])

(def ^:private ApproximateTaxes
  (let [by-sphere (fn [schema]
                    [:map {:closed true} [:federal schema] [:state schema] [:municipal schema]])]
    [:and
     [:map {:closed true}
      [:amounts {:optional true} (by-sphere amount-or-zero)]
      [:percentages {:optional true} (by-sphere percentage)]
      [:simples-percentage {:optional true} percentage]]
     [:fn {:error/message "informe só um: amounts, percentages ou simples_percentage"}
      #(= 1 (count %))]]))

(def ^:private IbsCbs
  [:map {:closed true}
   [:tax-situation (field/digits 3)]
   [:tax-classification (field/digits 6)]
   [:operation-code {:optional true} (field/digits 6)]
   [:personal-use {:optional true} [:boolean {:error/message "use true ou false"}]]])

(def Schema
  [:map {:closed true}
   [:series {:optional true} [:int {:min 1 :max 89999 :error/message "número inteiro de 1 a 89999"}]]
   [:competence-date [:fn {:error/message "data no formato AAAA-MM-DD"} date?]]
   [:customer {:optional true} Customer]
   [:service Service]
   [:amounts [:map {:closed true}
              [:service amount]
              [:unconditional-discount {:optional true} amount]
              [:conditional-discount {:optional true} amount]]]
   [:iss Iss]
   [:simples-apuration {:optional true}
    (field/one-of "all_in_simples" "iss_outside" "all_outside")]
   [:withholdings {:optional true} [:map {:closed true}
                                    [:social-security {:optional true} amount]
                                    [:income-tax {:optional true} amount]]]
   [:approximate-taxes {:optional true} ApproximateTaxes]
   [:ibs-cbs {:optional true} IbsCbs]])
