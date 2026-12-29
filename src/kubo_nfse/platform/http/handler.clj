(ns kubo-nfse.platform.http.handler
  (:require
   [kubo-nfse.platform.http.error-response :as error-response]
   [kubo-nfse.platform.http.wrap-exceptions :refer [wrap-exceptions]]
   [kubo-nfse.platform.http.wrap-json-response :refer [wrap-json-response]]
   [reitit.ring :as ring]))

(defn build
  "Monta o handler Ring a partir das rotas (reitit) dos módulos."
  [routes]
  (-> (ring/ring-handler
       (ring/router routes)
       (ring/create-default-handler
        {:not-found          (constantly (error-response/build 404 "not_found" "Recurso não encontrado."))
         :method-not-allowed (constantly (error-response/build 405 "method_not_allowed" "Método não permitido."))
         :not-acceptable     (constantly (error-response/build 406 "not_acceptable" "Formato não suportado."))}))
      wrap-exceptions
      wrap-json-response))
