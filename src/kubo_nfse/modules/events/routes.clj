(ns kubo-nfse.modules.events.routes
  (:require
   [kubo-nfse.modules.events.commands.configure-webhook :as configure-webhook]
   [kubo-nfse.modules.events.commands.remove-webhook :as remove-webhook]
   [kubo-nfse.modules.events.commands.rotate-webhook-secret :as rotate-webhook-secret]
   [kubo-nfse.modules.events.commands.test-webhook :as test-webhook]
   [kubo-nfse.modules.events.queries.get-webhook :as get-webhook]
   [kubo-nfse.modules.events.queries.list-events :as list-events]
   [kubo-nfse.platform.http.result-response :as result-response]
   [kubo-nfse.platform.secret :as secret]
   [ring.middleware.params :refer [wrap-params]]))

(def ^:private errors
  {:webhook-not-found [404 "Nenhum webhook configurado."]})

(defn- respond
  "O segredo, quando vem, aparece só nesta resposta e não pode ficar em cache."
  [{:keys [ok] :as result} status]
  (if (:secret ok)
    (assoc (result-response/build (update-in result [:ok :secret] secret/reveal) status errors)
           :headers {"Cache-Control" "no-store"})
    (result-response/build result status errors)))

(defn- index [deps]
  (fn [{:keys [api-client-id query-params]}]
    (respond (list-events/execute deps {:api-client-id api-client-id
                                        :page          (update-keys query-params keyword)})
             200)))

(defn- configure [deps]
  (fn [{:keys [api-client-id json]}]
    (let [result (configure-webhook/execute deps {:api-client-id api-client-id :webhook json})]
      (respond result (if (get-in result [:ok :secret]) 201 200)))))

(defn- with-client [execute deps status]
  (fn [request]
    (respond (execute deps (select-keys request [:api-client-id])) status)))

(defn routes [deps]
  [["/events" {:get {:handler    (index deps)
                     :middleware [wrap-params]}}]
   ["/webhook" {:get    (with-client get-webhook/execute deps 200)
                :put    (configure deps)
                :delete (with-client remove-webhook/execute deps 200)}]
   ["/webhook/rotate-secret" {:no-body? true
                              :post     (with-client rotate-webhook-secret/execute deps 200)}]
   ["/webhook/test" {:no-body? true
                     :post     (with-client test-webhook/execute deps 202)}]])
