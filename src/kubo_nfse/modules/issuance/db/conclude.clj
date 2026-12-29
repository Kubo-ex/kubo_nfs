(ns kubo-nfse.modules.issuance.db.conclude
  (:require
   [kubo-nfse.modules.issuance.db.change-status :refer [change-status!]]
   [kubo-nfse.modules.issuance.db.notify :refer [notify!]]
   [kubo-nfse.modules.issuance.db.save-document :refer [save-document!]]
   [next.jdbc :as jdbc]))

(defn conclude!
  "Leva a emissão ao resultado e avisa o cliente, na mesma transação. `result`: {:changes colunas
  :nfse-xml bytes? :details dados do evento}. Se outro job concluiu antes, não faz nada."
  [ds {:keys [id] :as issuance} to {:keys [changes nfse-xml details]}]
  (jdbc/with-transaction [tx ds]
    (when (change-status! tx issuance to {:changes changes :detail details})
      (when nfse-xml
        (save-document! tx id "nfse" nfse-xml))
      (notify! tx issuance (str "issuance." (name to)) details))))
