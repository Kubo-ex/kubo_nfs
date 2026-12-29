(ns kubo-nfse.system
  "Componentes de cada processo (ADR-0011): `api` e `worker` partem do mesmo código,
  mas cada um só recebe a configuração que usa."
  (:require
   [integrant.core :as ig]
   [kubo-nfse.integrations.sefin.endpoints :as sefin-endpoints]
   [kubo-nfse.modules.api-clients.queries.authenticate :as authenticate]
   [kubo-nfse.modules.api-clients.queries.authenticate-admin :as authenticate-admin]
   [kubo-nfse.modules.api-clients.routes :as api-clients-routes]
   [kubo-nfse.modules.certificates.jobs :as certificates-jobs]
   [kubo-nfse.modules.certificates.routes :as certificates-routes]
   [kubo-nfse.modules.documentation.routes :as documentation-routes]
   [kubo-nfse.modules.events.jobs :as events-jobs]
   [kubo-nfse.modules.events.routes :as events-routes]
   [kubo-nfse.modules.issuance.jobs :as issuance-jobs]
   [kubo-nfse.modules.issuance.routes :as issuance-routes]
   [kubo-nfse.modules.monitoring.jobs :as monitoring-jobs]
   [kubo-nfse.modules.monitoring.routes :as monitoring-routes]
   [kubo-nfse.modules.municipalities.routes :as municipalities-routes]
   [kubo-nfse.modules.taxpayers.routes :as taxpayers-routes]
   [kubo-nfse.platform.crypto.custody-keys :as custody-keys]
   [kubo-nfse.platform.db.datasource :as datasource]
   [kubo-nfse.platform.http.handler :as handler]
   [kubo-nfse.platform.http.wrap-authentication :refer [wrap-authentication]]
   [kubo-nfse.platform.http.wrap-json-body :refer [wrap-json-body]]
   [kubo-nfse.platform.queue.rescue :as rescue]
   [kubo-nfse.platform.queue.runner :as runner]
   [kubo-nfse.platform.scheduler :as scheduler]
   [ring.adapter.jetty :as jetty])
  (:import
   (org.eclipse.jetty.server Server)))

(defn- reject-worker-keys!
  "A api que recebe a chave mestra desfaz a separação do ADR-0007: melhor não subir."
  [{:keys [certificates]}]
  (when (or (:keks certificates) (:upload-private-key certificates))
    (throw (ex-info "CERTIFICATE_KEKS e UPLOAD_PRIVATE_KEY são só do worker: remova-as do ambiente da api" {}))))

(defn system-config [process config]
  (when (= :api process)
    (reject-worker-keys! config))
  (case process
    :api    {::db   (:db config)
             ::http (assoc (:http config)
                           :db          (ig/ref ::db)
                           :private-network-allowed? (get-in config [:webhooks :private-network-allowed?])
                           :admin-api-key (get-in config [:admin :api-key])
                           :upload-public-key (get-in config [:certificates :upload-public-key]))}
    :worker {::db        (:db config)
             ::heartbeat (assoc (:worker config) :db (ig/ref ::db))
             ::rescue    (assoc (:worker config) :db (ig/ref ::db))
             ::resuming  {:db (ig/ref ::db)}
             ::webhooks  {:db (ig/ref ::db)
                          :id (get-in config [:worker :id])
                          :poll-interval-ms (get-in config [:worker :poll-interval-ms])
                          :private-network-allowed? (get-in config [:webhooks :private-network-allowed?])
                          :upload-private-key (get-in config [:certificates :upload-private-key])}
             ::queue     (merge (:worker config)
                                (select-keys (:certificates config) [:keks :upload-private-key])
                                ;; `:sefin` só vem na configuração dos testes.
                                {:db (ig/ref ::db) :sefin (:sefin config sefin-endpoints/default)})}))

(defn- halt-quietly! [system]
  (try (ig/halt! system) (catch Exception _ nil)))

(defn start!
  "Sobe o processo. Em falha, encerra o que já subiu e relança a causa original:
  a exceção do Integrant carrega a configuração inteira nos dados."
  [process config]
  (try
    (ig/init (system-config process config))
    (catch clojure.lang.ExceptionInfo e
      (some-> (ex-data e) :system halt-quietly!)
      (throw (or (ex-cause e) e)))))

(defn stop! [system]
  (ig/halt! system))

(defmethod ig/init-key ::db [_ config]
  (datasource/create config))

(defn- routes
  "Tudo em `/v1` exige chave: a do administrador para gerir clientes e a lista de municípios, a do
  cliente para o resto. Uma não abre as rotas da outra. A autenticação vem antes da leitura do corpo."
  [deps]
  [(monitoring-routes/routes deps)
   (documentation-routes/routes)
   (into ["/v1" {:middleware [[wrap-authentication #(authenticate-admin/execute deps {:api-key %})]]}]
         cat
         [(api-clients-routes/routes deps)
          (municipalities-routes/admin-routes deps)])
   (into ["/v1" {:middleware [[wrap-authentication #(authenticate/execute deps {:api-key %})]
                              wrap-json-body]}]
         cat
         [(taxpayers-routes/routes deps)
          (certificates-routes/routes deps)
          (issuance-routes/routes deps)
          (events-routes/routes deps)
          (municipalities-routes/routes deps)])])

(defmethod ig/init-key ::http [_ {:keys [db host port admin-api-key private-network-allowed? upload-public-key]}]
  (jetty/run-jetty (handler/build (routes {:ds                db
                                           :admin-api-key     admin-api-key
                                           :private-network-allowed? private-network-allowed?
                                           :upload-public-key (custody-keys/public-key upload-public-key)}))
                   {:host host :port port :join? false :send-server-version? false}))

(defmethod ig/halt-key! ::http [_ ^Server server]
  (.stop server))

(defmethod ig/init-key ::heartbeat [_ {:keys [db] :as config}]
  (monitoring-jobs/start-heartbeat! {:ds db} config))

(defmethod ig/halt-key! ::heartbeat [_ executor]
  (scheduler/stop! executor))

(defmethod ig/init-key ::rescue [_ {:keys [db lock-timeout-ms]}]
  (scheduler/start! "recuperação de jobs abandonados" (quot lock-timeout-ms 2)
                    #(rescue/rescue-abandoned! db lock-timeout-ms)))

(defmethod ig/halt-key! ::rescue [_ executor]
  (scheduler/stop! executor))

(defmethod ig/init-key ::resuming [_ {:keys [db]}]
  (issuance-jobs/start-resuming! {:ds db}))

(defmethod ig/halt-key! ::resuming [_ executor]
  (scheduler/stop! executor))

(defn- job-handlers
  "Tipo de job → tratador. Cada módulo acrescenta os seus."
  [deps]
  (merge (certificates-jobs/handlers deps)
         (issuance-jobs/handlers deps)))

(def ^:private shutdown-timeout-ms 30000)

(defmethod ig/init-key ::queue [_ {:keys [db id concurrency poll-interval-ms keks upload-private-key sefin]}]
  (runner/start! db {:queue            "default"
                     :handlers         (job-handlers {:ds                 db
                                                      :sefin              sefin
                                                      :keyring            (custody-keys/keyring keks)
                                                      :upload-private-key (custody-keys/private-key upload-private-key)})
                     :worker-id        id
                     :concurrency      concurrency
                     :poll-interval-ms poll-interval-ms}))

(defmethod ig/halt-key! ::queue [_ queue]
  (runner/stop! queue shutdown-timeout-ms))

(def ^:private webhook-concurrency
  "Entregas quase só esperam a rede."
  16)

(defmethod ig/init-key ::webhooks [_ {:keys [db id poll-interval-ms private-network-allowed? upload-private-key]}]
  (runner/start! db {:queue            "webhooks"
                     :handlers         (events-jobs/handlers
                                        {:ds                       db
                                         :private-network-allowed? private-network-allowed?
                                         :upload-private-key       (custody-keys/private-key upload-private-key)})
                     :worker-id        id
                     :concurrency      webhook-concurrency
                     :poll-interval-ms poll-interval-ms}))

(defmethod ig/halt-key! ::webhooks [_ queue]
  (runner/stop! queue shutdown-timeout-ms))
