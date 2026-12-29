(ns kubo-nfse.modules.issuance.db.save-document
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn save-document!
  "`kind`: dps ou nfse. O XML é guardado exatamente como foi assinado."
  [tx issuance-id kind ^bytes xml]
  (query/run! tx {:insert-into :issuance-documents
                  :values      [{:issuance-id issuance-id :kind kind :xml xml}]}))
