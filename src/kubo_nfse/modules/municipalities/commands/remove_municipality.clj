(ns kubo-nfse.modules.municipalities.commands.remove-municipality
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn execute [{:keys [ds]} {:keys [code]}]
  (if-let [[removed] (seq (query/run! ds {:delete-from :municipalities
                                          :where       [:= :code code]
                                          :returning   [:code]}))]
    {:ok removed}
    {:error {:code :municipality-not-found}}))
