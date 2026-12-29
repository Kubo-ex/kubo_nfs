(ns kubo-nfse.modules.monitoring.routes
  (:require
   [kubo-nfse.modules.monitoring.queries.check-health :as check-health]
   [kubo-nfse.platform.http.error-response :as error-response]))

(defn- health [deps]
  (fn [_request]
    (let [{:keys [ok]} (check-health/execute deps {})]
      (if ok
        {:status 200 :body ok}
        (error-response/build 503 "database_unavailable" "Banco de dados indisponível.")))))

(defn routes [deps]
  [["/health" {:get (health deps)}]])
