(ns kubo-nfse.support.issuance
  "Dados fictícios de emissão.")

(def taxpayer
  {:document           "12ABC34501DE35"
   :document-type      "cnpj"
   :municipality-code  "3550308"
   :simples-nacional   "not_opted"
   :special-tax-regime "none"
   :environment        "homologation"})

(def emission
  {:series      1
   :number      42
   :issued-at   (java.time.OffsetDateTime/parse "2026-12-29T10:00:00-03:00")
   :application "kubo_nfse-teste"})

(def minimal-request
  {:competence-date "2026-12-29"
   :service         {:national-tax-code "010101"
                     :description       "Desenvolvimento de software"
                     :municipality-code "3550308"}
   :amounts         {:service 1500.5M}
   :iss             {:taxation "taxable"}})

(def customer
  {:document               "529.982.247-25"
   :name                   "Tomador Fictício"
   :municipal-registration "987"
   :address                {:municipality-code "3304557"
                            :postal-code       "20040002"
                            :street            "Rua Exemplo"
                            :number            "S/N"
                            :complement        "Sala 1"
                            :district          "Centro"}
   :phone                  "2133334444"
   :email                  "tomador@example.com"})

(def full-request
  (-> minimal-request
      (assoc :customer customer
             :withholdings {:social-security 165.06M :income-tax 22.51M}
             :approximate-taxes {:amounts {:federal 200 :state 0 :municipal 75.03M}}
             :ibs-cbs {:tax-situation "000" :tax-classification "000001"
                       :operation-code "100301" :personal-use false})
      (update :service assoc :municipal-tax-code "001" :nbs-code "115022000")
      (update :amounts assoc :unconditional-discount 100 :conditional-discount 0.5M)
      (update :iss assoc :withheld-by "customer" :rate 5)))
