(ns kubo-nfse.modules.issuance.db.conclude
  (:require
   [kubo-nfse.modules.issuance.db.change-status :refer [change-status!]]
   [kubo-nfse.modules.issuance.db.notify :refer [notify!]]
   [next.jdbc :as jdbc]))

(defn conclude!
  "Leva a emissão ao resultado e avisa o cliente, na mesma transação. `result`: {:changes colunas
  :save-documents! função da transação, opcional, :details dados do evento}. Se outro job concluiu antes, não faz nada."
  [ds issuance to {:keys [changes save-documents! details]}]
  (jdbc/with-transaction [tx ds]
    (when (change-status! tx issuance to {:changes changes :detail details})
      (when save-documents!
        (save-documents! tx))
      (notify! tx issuance (str "issuance." (name to)) details))))
