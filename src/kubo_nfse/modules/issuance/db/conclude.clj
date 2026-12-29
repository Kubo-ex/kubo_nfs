(ns kubo-nfse.modules.issuance.db.conclude
  (:require
   [kubo-nfse.modules.issuance.db.change-status :refer [change-status!]]
   [kubo-nfse.modules.issuance.db.save-document :refer [save-document!]]
   [kubo-nfse.platform.outbox.record :refer [record!]]
   [next.jdbc :as jdbc]))

(defn conclude!
  "Leva a emissão ao resultado e avisa o cliente, na mesma transação. `result`: {:changes colunas
  :nfse-xml bytes? :details dados do evento}. Se outro job concluiu antes, não faz nada."
  [ds {:keys [id api-client-id taxpayer-id environment] :as issuance} to {:keys [changes nfse-xml details]}]
  (jdbc/with-transaction [tx ds]
    (when (change-status! tx issuance to {:changes changes :detail details})
      (when nfse-xml
        (save-document! tx id "nfse" nfse-xml))
      (record! tx {:api-client-id api-client-id
                   :type          (str "issuance." (name to))
                   :payload       (merge {:issuance_id (str id)
                                          :taxpayer_id (str taxpayer-id)
                                          :environment environment}
                                         details)}))))
