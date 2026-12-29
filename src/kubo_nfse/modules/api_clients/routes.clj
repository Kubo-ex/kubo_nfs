(ns kubo-nfse.modules.api-clients.routes
  "Administração dos clientes de API. Só a chave do administrador abre estas rotas."
  (:require
   [kubo-nfse.modules.api-clients.commands.disable-client :as disable-client]
   [kubo-nfse.modules.api-clients.commands.register-client :as register-client]
   [kubo-nfse.modules.api-clients.commands.rotate-api-key :as rotate-api-key]
   [kubo-nfse.modules.api-clients.queries.list-clients :as list-clients]
   [kubo-nfse.platform.http.result-response :as result-response]
   [kubo-nfse.platform.http.wrap-json-body :refer [wrap-json-body]]
   [kubo-nfse.platform.secret :as secret]))

(def ^:private errors
  {:api-client-not-found [404 "Cliente não encontrado ou desativado."]})

(defn- with-key
  "Resposta com a chave em claro, que só aparece uma vez e não pode ficar em cache."
  [{:keys [ok] :as result} status]
  (cond-> (result-response/build (cond-> result ok (update-in [:ok :api-key] secret/reveal)) status errors)
    ok (assoc :headers {"Cache-Control" "no-store"})))

(defn- identifier [{:keys [path-params]}]
  {:api-client-id (parse-uuid (:id path-params))})

(defn- register [deps]
  (fn [{:keys [json]}]
    (with-key (register-client/execute deps json) 201)))

(defn- index [deps]
  (fn [_request]
    (result-response/build (list-clients/execute deps {}) 200 errors)))

(defn- rotate [deps]
  (fn [request]
    (with-key (rotate-api-key/execute deps (identifier request)) 200)))

(defn- disable [deps]
  (fn [request]
    (result-response/build (disable-client/execute deps (identifier request)) 200 errors)))

(defn routes [deps]
  [["/clients" {:get  (index deps)
                :post {:handler    (register deps)
                       :middleware [wrap-json-body]}}]
   ["/clients/:id" {:delete (disable deps)}]
   ["/clients/:id/rotate-key" {:post (rotate deps)}]])
