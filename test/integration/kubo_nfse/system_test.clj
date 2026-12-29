(ns kubo-nfse.system-test
  "Sobe os processos de verdade."
  (:require
   [clojure.test :refer [deftest is use-fixtures]]
   [kubo-nfse.modules.monitoring.commands.record-heartbeat :as record-heartbeat]
   [kubo-nfse.modules.monitoring.queries.check-health :as check-health]
   [kubo-nfse.platform.db.datasource :as datasource]
   [kubo-nfse.platform.db.migrate :as migrate]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.support.custody :as custody]
   [kubo-nfse.support.database :as database :refer [*ds*]]
   [kubo-nfse.support.wait :as wait]
   [kubo-nfse.system :as system])
  (:import
   (java.net URI)
   (java.net.http HttpClient HttpRequest HttpResponse$BodyHandlers)
   (org.eclipse.jetty.server Server ServerConnector)))

(use-fixtures :each database/with-empty-database)

(defn- config [certificates]
  {:environment "homologation"
   :certificates certificates
   :db          database/*config*
   :http        {:host "127.0.0.1" :port 0}
   :worker      {:id                    "teste"
                 :heartbeat-interval-ms 100
                 :concurrency           2
                 :poll-interval-ms      50
                 :lock-timeout-ms       60000}})

(defn- get-status [port path]
  (.statusCode (.send (HttpClient/newHttpClient)
                      (.build (HttpRequest/newBuilder (URI. (str "http://127.0.0.1:" port path))))
                      (HttpResponse$BodyHandlers/ofString))))

(defn- heartbeats []
  (query/run! *ds* {:select [:*] :from :worker-heartbeats}))

(deftest migrations-are-repeatable
  (migrate/migrate! *ds*)
  (migrate/migrate! *ds*)
  (is (= [] (heartbeats))))

(deftest api-process
  (let [system (system/start! :api (config (custody/api-config)))
        server ^Server (::system/http system)
        port   (.getLocalPort ^ServerConnector (first (.getConnectors server)))]
    (try
      (is (= 200 (get-status port "/health")))
      (is (= #{::system/db ::system/http} (set (keys system))) "a api não executa jobs")
      (finally (system/stop! system)))
    (is (.isStopped server))))

(deftest worker-process
  (migrate/migrate! *ds*)
  (let [system (system/start! :worker (config (custody/worker-config)))]
    (try
      (is (not (contains? system ::system/http)))
      (is (wait/until #(let [[{:keys [started-at last-seen-at]}] (heartbeats)]
                         (.after ^java.util.Date last-seen-at started-at))))
      (finally (system/stop! system)))))

(deftest custody-keys-stay-in-their-process
  (migrate/migrate! *ds*)
  (is (thrown-with-msg? Exception #"são só do worker"
                        (system/start! :api (config (merge (custody/worker-config)
                                                           (select-keys (custody/api-config) [:upload-public-key]))))))
  (is (thrown-with-msg? Exception #"Defina UPLOAD_PUBLIC_KEY"
                        (system/start! :api (config (assoc (custody/api-config) :upload-public-key nil)))))
  (is (thrown-with-msg? Exception #"Defina CERTIFICATE_KEKS" (system/start! :worker (config (custody/api-config))))))

(deftest failed-start-does-not-expose-config
  (let [e (try (system/start! :worker (config (custody/worker-config))) nil ; banco sem migrações
               (catch Exception e e))]
    (is (instance? java.sql.SQLException e))))

(deftest unreachable-database
  (let [ds (datasource/create (assoc database/*config* :jdbc-url "jdbc:postgresql://127.0.0.1:1/x"))]
    (is (= {:error {:code :database-unavailable}} (check-health/execute {:ds ds} {})))))

(deftest heartbeat-of-unknown-worker
  (migrate/migrate! *ds*)
  (is (= {:error {:code :worker-not-registered}}
         (record-heartbeat/execute {:ds *ds*} {:worker-id "desconhecido"}))))
