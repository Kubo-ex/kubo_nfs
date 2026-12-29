(ns kubo-nfse.modules.taxpayers.routes
  (:require
   [kubo-nfse.modules.taxpayers.commands.register-taxpayer :as register-taxpayer]
   [kubo-nfse.modules.taxpayers.commands.update-taxpayer :as update-taxpayer]
   [kubo-nfse.modules.taxpayers.queries.get-taxpayer :as get-taxpayer]
   [kubo-nfse.platform.http.result-response :as result-response]))

(def ^:private errors
  {:environment-not-allowed [422 "Esta instância só aceita contribuintes de homologação."]
   :taxpayer-already-exists [409 "Já existe um contribuinte com este documento neste ambiente."]
   :taxpayer-not-found      [404 "Contribuinte não encontrado."]})

(defn- register [deps]
  (fn [{:keys [api-client-id json]}]
    (result-response/build (register-taxpayer/execute deps {:api-client-id api-client-id
                                                            :taxpayer      json})
                           201 errors)))

(defn- show [deps]
  (fn [{:keys [api-client-id path-params]}]
    (result-response/build (get-taxpayer/execute deps {:api-client-id api-client-id
                                                       :taxpayer-id   (parse-uuid (:id path-params))})
                           200 errors)))

(defn- change [deps]
  (fn [{:keys [api-client-id json path-params]}]
    (result-response/build (update-taxpayer/execute deps {:api-client-id api-client-id
                                                          :taxpayer-id   (parse-uuid (:id path-params))
                                                          :changes       json})
                           200 errors)))

(defn routes [deps]
  [["/taxpayers" {:post (register deps)}]
   ["/taxpayers/:id" {:get   (show deps)
                      :patch (change deps)}]])
