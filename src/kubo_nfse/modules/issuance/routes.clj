(ns kubo-nfse.modules.issuance.routes
  (:require
   [kubo-nfse.modules.issuance.commands.request-cancellation :as request-cancellation]
   [kubo-nfse.modules.issuance.commands.request-issuance :as request-issuance]
   [kubo-nfse.modules.issuance.queries.get-document :as get-document]
   [kubo-nfse.modules.issuance.queries.get-issuance :as get-issuance]
   [kubo-nfse.platform.http.result-response :as result-response]
   [kubo-nfse.platform.http.wrap-environment :refer [wrap-environment]]))

(def ^:private errors
  {:invalid-idempotency-key [400 "Envie o cabeçalho Idempotency-Key, com até 200 caracteres e sem espaços."]
   :idempotency-key-reused  [409 "Esta Idempotency-Key já foi usada em um pedido diferente."]
   :taxpayer-not-found      [404 "Contribuinte não encontrado."]
   :no-signing-certificate  [409 "O contribuinte não tem um certificado válido que possa assinar."]
   :issuance-not-found      [404 "Emissão não encontrada."]
   :issuance-not-authorized [409 "Só uma nota autorizada pode ser cancelada."]
   :document-not-available  [404 "Este documento ainda não existe."]
   :archive-unavailable     [503 "O armazenamento dos XMLs não respondeu. Tente de novo em instantes."]})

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

(defn- cancel [deps]
  (fn [request]
    (result-response/build (request-cancellation/execute deps (assoc (identifiers request)
                                                                     :cancellation (:json request)))
                           202 errors)))

(defn- show-xml [deps kind]
  (fn [request]
    (let [result (get-document/execute deps (assoc (identifiers request) :kind kind))]
      (cond-> (result-response/build result 200 errors)
        (:ok result) (assoc :headers {"Content-Type" "application/xml"})))))

(defn routes [deps]
  [["/issuances" {:post {:handler    (request-new deps)
                         :middleware [wrap-environment]}}]
   ["/issuances/:id" {:get (show deps)}]
   ["/issuances/:id/xml" {:get (show-xml deps "nfse")}]
   ["/issuances/:id/cancel" {:post (cancel deps)}]
   ["/issuances/:id/cancellation/xml" {:get (show-xml deps "cancellation")}]])
