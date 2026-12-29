(ns kubo-nfse.main
  "Entrada: `api`, `worker` ou `migrate`."
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.config :as config]
   [kubo-nfse.platform.db.datasource :as datasource]
   [kubo-nfse.platform.db.migrate :as migrate]
   [kubo-nfse.system :as system])
  (:gen-class))

(defn- run-process! [process]
  (let [config (config/load-config)
        system (system/start! process config)]
    (.addShutdownHook (Runtime/getRuntime)
                      (Thread. #(do (log/info "Encerrando" (name process))
                                    (system/stop! system))))
    (log/info "Processo" (name process) "iniciado em" (:environment config))))

(defn- run-migrations! []
  (migrate/migrate! (datasource/create (:db (config/load-config))))
  (log/info "Migrações aplicadas"))

(defn -main [& [command]]
  (try
    (case command
      "api"     (run-process! :api)
      "worker"  (run-process! :worker)
      "migrate" (do (run-migrations!) (System/exit 0))
      (do (binding [*out* *err*]
            (println "Uso: kubo_nfse <api|worker|migrate>"))
          (System/exit 2)))
    (catch Exception e
      (log/error "Falha ao iniciar:" (or (ex-message e) (class e)))
      (System/exit 1))))
