(ns kubo-nfse.modules.issuance.queries.get-nfse-xml
  (:require
   [kubo-nfse.modules.issuance.queries.get-issuance :as get-issuance]
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Bytes do XML da NFS-e autorizada."
  [{:keys [ds] :as deps} {:keys [issuance-id] :as input}]
  (let [{:keys [error]} (get-issuance/execute deps input)
        [document]      (when-not error
                          (query/run! ds {:select [:xml]
                                          :from   [:issuance-documents]
                                          :where  [:and [:= :issuance-id issuance-id] [:= :kind "nfse"]]}))]
    (cond
      error    {:error error}
      document {:ok (:xml document)}
      :else    {:error {:code :nfse-not-available}})))
