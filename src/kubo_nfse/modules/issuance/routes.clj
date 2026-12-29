(ns kubo-nfse.modules.issuance.routes
  (:require
   [kubo-nfse.modules.issuance.commands.request-issuance :as request-issuance]
   [kubo-nfse.modules.issuance.queries.get-issuance :as get-issuance]
   [kubo-nfse.modules.issuance.queries.get-nfse-xml :as get-nfse-xml]
   [kubo-nfse.platform.http.result-response :as result-response]
   [kubo-nfse.platform.http.wrap-environment :refer [wrap-environment]]))

(def ^:private errors
  {:invalid-idempotency-key [400 "Envie o cabeçalho Idempotency-Key, com até 200 caracteres e sem espaços."]
   :idempotency-key-reused  [409 "Esta Idempotency-Key já foi usada em um pedido diferente."]
   :taxpayer-not-found      [404 "Contribuinte não encontrado."]
   :no-signing-certificate  [409 "O contribuinte não tem um certificado válido que possa assinar."]
   :issuance-not-found      [404 "Emissão não encontrada."]
   :nfse-not-available      [404 "A nota ainda não foi autorizada."]})

(defn- request-new [deps]
  (fn [{:keys [api-client-id environment headers json]}]
    (let [taxpayer-id (:taxpayer-id json)]
      (result-response/build (request-issuance/execute deps {:api-client-id   api-client-id
                                                             :environment     environment
                                                             :idempotency-key (get headers "idempotency-key")
                                                             :taxpayer-id     (when (string? taxpayer-id)
                                                                                (parse-uuid taxpayer-id))
                                                             :request         (dissoc json :taxpayer-id)})
                             202 errors))))

(defn- identifiers [{:keys [api-client-id path-params]}]
  {:api-client-id api-client-id
   :issuance-id   (parse-uuid (:id path-params))})

(defn- show [deps]
  (fn [request]
    (result-response/build (get-issuance/execute deps (identifiers request)) 200 errors)))

(defn- show-xml [deps]
  (fn [request]
    (let [result (get-nfse-xml/execute deps (identifiers request))]
      (cond-> (result-response/build result 200 errors)
        (:ok result) (assoc :headers {"Content-Type" "application/xml"})))))

(defn routes [deps]
  [["/issuances" {:post {:handler    (request-new deps)
                         :middleware [wrap-environment]}}]
   ["/issuances/:id" {:get (show deps)}]
   ["/issuances/:id/xml" {:get (show-xml deps)}]])
