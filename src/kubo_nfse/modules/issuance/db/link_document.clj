(ns kubo-nfse.modules.issuance.db.link-document
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn link-document!
  "Liga à emissão um XML já guardado. `kind`: dps, nfse ou cancellation."
  [tx issuance-id kind xml-id]
  (query/run! tx {:insert-into :issuance-documents
                  :values      [{:issuance-id issuance-id :kind kind :xml-id xml-id}]}))
