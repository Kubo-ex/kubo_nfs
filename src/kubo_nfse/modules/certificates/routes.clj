(ns kubo-nfse.modules.certificates.routes
  (:require
   [kubo-nfse.modules.certificates.commands.revoke-certificate :as revoke-certificate]
   [kubo-nfse.modules.certificates.commands.submit-certificate :as submit-certificate]
   [kubo-nfse.modules.certificates.queries.get-certificate :as get-certificate]
   [kubo-nfse.platform.http.result-response :as result-response]))

(def ^:private errors
  {:taxpayer-not-found    [404 "Contribuinte não encontrado."]
   :certificate-not-found [404 "Certificado não encontrado."]})

(defn- identifiers [{:keys [api-client-id path-params]}]
  {:api-client-id  api-client-id
   :taxpayer-id    (parse-uuid (:id path-params))
   :certificate-id (some-> (:certificate-id path-params) parse-uuid)})

(defn- submit [deps]
  (fn [request]
    (result-response/build (submit-certificate/execute deps (assoc (identifiers request)
                                                                   :certificate (:json request)))
                           202 errors)))

(defn- show [deps]
  (fn [request]
    (result-response/build (get-certificate/execute deps (identifiers request)) 200 errors)))

(defn- revoke [deps]
  (fn [request]
    (result-response/build (revoke-certificate/execute deps (identifiers request)) 200 errors)))

(defn routes [deps]
  [["/taxpayers/:id/certificates" {:post (submit deps)}]
   ["/taxpayers/:id/certificates/:certificate-id" {:get    (show deps)
                                                   :delete (revoke deps)}]])
