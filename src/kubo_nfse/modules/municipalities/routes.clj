(ns kubo-nfse.modules.municipalities.routes
  (:require
   [clojure.string :as str]
   [kubo-nfse.modules.municipalities.commands.remove-municipality :as remove-municipality]
   [kubo-nfse.modules.municipalities.commands.save-municipality :as save-municipality]
   [kubo-nfse.modules.municipalities.queries.list-municipalities :as list-municipalities]
   [kubo-nfse.platform.http.result-response :as result-response]
   [kubo-nfse.platform.http.wrap-json-body :refer [wrap-json-body]]
   [ring.middleware.params :refer [wrap-params]]))

(def ^:private errors
  {:municipality-not-found [404 "Município não está na lista."]})

(defn- index [deps]
  (fn [{:keys [query-params]}]
    (let [filters (update-keys query-params #(keyword (str/replace % "_" "-")))]
      (result-response/build (list-municipalities/execute deps {:filters filters}) 200 errors))))

(defn- save [deps]
  (fn [{:keys [path-params json]}]
    (result-response/build (save-municipality/execute deps {:code (:code path-params) :municipality json})
                           200 errors)))

(defn- delete [deps]
  (fn [{:keys [path-params]}]
    (result-response/build (remove-municipality/execute deps {:code (:code path-params)}) 200 errors)))

(defn routes
  "Consulta, com a chave do cliente."
  [deps]
  [["/municipalities" {:get {:handler    (index deps)
                             :middleware [wrap-params]}}]])

(defn admin-routes
  "Preenchimento da lista, com a chave do administrador."
  [deps]
  [["/municipalities/:code" {:put    {:handler    (save deps)
                                      :middleware [wrap-json-body]}
                             :delete (delete deps)}]])
