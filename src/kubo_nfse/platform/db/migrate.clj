(ns kubo-nfse.platform.db.migrate
  (:require
   [migratus.core :as migratus]))

(defn migrate!
  "Aplica as migrações pendentes. Lança exceção se alguma falhar."
  [ds]
  (let [result (migratus/migrate {:store         :database
                                  :migration-dir "migrations"
                                  :db            {:datasource ds}})]
    (when (some? result)
      (throw (ex-info "Falha ao aplicar as migrações" {:result result})))))
