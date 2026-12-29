(ns kubo-nfse.system
  "Componentes de cada processo (ADR-0011): `api` e `worker` partem do mesmo código,
  mas cada um só recebe a configuração que usa."
  (:require
   [integrant.core :as ig]
   [kubo-nfse.modules.api-clients.queries.authenticate :as authenticate]
   [kubo-nfse.modules.monitoring.jobs :as monitoring-jobs]
   [kubo-nfse.modules.monitoring.routes :as monitoring-routes]
   [kubo-nfse.modules.taxpayers.routes :as taxpayers-routes]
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

(defn system-config [process config]
  (case process
    :api    {::db   (:db config)
             ::http (assoc (:http config)
                           :db          (ig/ref ::db)
                           :environment (:environment config))}
    :worker {::db        (:db config)
             ::heartbeat (assoc (:worker config) :db (ig/ref ::db))
             ::rescue    (assoc (:worker config) :db (ig/ref ::db))
             ::queue     (assoc (:worker config) :db (ig/ref ::db))}))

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
  "Tudo em `/v1` exige chave de API. A autenticação vem antes da leitura do corpo."
  [deps]
  [(monitoring-routes/routes deps)
   (into ["/v1" {:middleware [[wrap-authentication #(authenticate/execute deps {:api-key %})]
                              wrap-json-body]}]
         (taxpayers-routes/routes deps))])

(defmethod ig/init-key ::http [_ {:keys [db environment host port]}]
  (jetty/run-jetty (handler/build (routes {:ds db :environment environment}))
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

(def ^:private job-handlers
  "Tipo de job → tratador. Cada módulo acrescenta os seus."
  {})

(def ^:private shutdown-timeout-ms 30000)

(defmethod ig/init-key ::queue [_ {:keys [db id concurrency poll-interval-ms]}]
  (runner/start! db {:queue            "default"
                     :handlers         job-handlers
                     :worker-id        id
                     :concurrency      concurrency
                     :poll-interval-ms poll-interval-ms}))

(defmethod ig/halt-key! ::queue [_ queue]
  (runner/stop! queue shutdown-timeout-ms))
