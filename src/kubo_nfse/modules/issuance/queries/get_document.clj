(ns kubo-nfse.modules.issuance.queries.get-document
  (:require
   [kubo-nfse.integrations.archive.open :as archive]
   [kubo-nfse.modules.issuance.queries.get-issuance :as get-issuance]
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Bytes do XML de uma emissão. `kind`: dps, nfse ou cancellation."
  [{:keys [ds archive] :as deps} {:keys [issuance-id kind] :as input}]
  (let [{:keys [error]} (get-issuance/execute deps input)
        [document]      (when-not error
                          (query/run! ds {:select [:xml-id]
                                          :from   [:issuance-documents]
                                          :where  [:and [:= :issuance-id issuance-id] [:= :kind kind]]}))]
    (cond
      error    {:error error}
      document (archive/open ds archive (:xml-id document))
      :else    {:error {:code :document-not-available}})))
