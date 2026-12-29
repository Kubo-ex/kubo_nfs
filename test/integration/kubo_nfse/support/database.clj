(ns kubo-nfse.support.database
  "Banco descartável para testes de integração, criado e apagado por teste."
  (:require
   [clojure.string :as str]
   [kubo-nfse.platform.db.datasource :as datasource]
   [kubo-nfse.platform.db.migrate :as migrate]
   [kubo-nfse.platform.secret :as secret]
   [next.jdbc :as jdbc]))

(def ^:private server-url
  (or (System/getenv "TEST_DB_SERVER_URL") "jdbc:postgresql://127.0.0.1:5543/"))

(defn- db-config [database]
  {:jdbc-url (str server-url database)
   :user     (or (System/getenv "TEST_DB_USER") "kubo_nfse")
   :password (secret/secret (or (System/getenv "TEST_DB_PASSWORD") "kubo_nfse_dev"))})

(def ^:dynamic *config* "Configuração `:db` do banco do teste." nil)
(def ^:dynamic *ds* "Datasource do banco do teste." nil)

(defn with-empty-database [f]
  (let [database (str "kubo_nfse_test_" (str/replace (str (random-uuid)) "-" ""))
        admin    (datasource/create (db-config "postgres"))
        config   (db-config database)]
    (jdbc/execute! admin [(str "CREATE DATABASE " database)])
    (try
      (binding [*config* config
                *ds*     (datasource/create config)]
        (f))
      (finally
        (jdbc/execute! admin [(str "DROP DATABASE " database " WITH (FORCE)")])))))

(defn with-migrated-database [f]
  (with-empty-database #(do (migrate/migrate! *ds*) (f))))
