(ns kubo-nfse.modules.issuance.db.notify
  (:require
   [kubo-nfse.platform.outbox.record :refer [record!]]))

(defn notify!
  "Avisa o cliente sobre a emissão. Último passo da transação."
  [tx {:keys [id api-client-id taxpayer-id environment]} type details]
  (record! tx {:api-client-id api-client-id
               :type          type
               :payload       (merge {:issuance_id (str id)
                                      :taxpayer_id (str taxpayer-id)
                                      :environment environment}
                                     details)}))
