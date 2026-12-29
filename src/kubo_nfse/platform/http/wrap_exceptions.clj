(ns kubo-nfse.platform.http.wrap-exceptions
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.platform.http.error-response :as error-response]))

(defn wrap-exceptions
  "Registra a exceção e responde 500 sem expor detalhes internos."
  [handler]
  (fn [request]
    (try
      (handler request)
      (catch Exception e
        (log/error e "Erro não tratado em" (name (:request-method request)) (:uri request))
        (error-response/build 500 "internal_error" "Erro interno.")))))
