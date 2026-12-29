(ns kubo-nfse.modules.monitoring.queries.check-health
  (:require
   [kubo-nfse.platform.db.query :as query])
  (:import
   (java.sql SQLException)))

(defn execute
  "Confirma que o banco responde."
  [{:keys [ds]} _input]
  (try
    (query/run! ds {:select [[[:inline 1] :ok]]})
    {:ok {:status "ok"}}
    (catch SQLException _
      {:error {:code :database-unavailable}})))
