(ns kubo-nfse.modules.certificates.db.lock-taxpayer
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn lock-taxpayer!
  "Um de cada vez por contribuinte: envio, ativação e revogação não se cruzam. Vale até o fim da
  transação."
  [tx taxpayer-id]
  (query/run! tx {:select [[[:pg_advisory_xact_lock [:hashtextextended (str "certificates:" taxpayer-id) 0]]]]}))
