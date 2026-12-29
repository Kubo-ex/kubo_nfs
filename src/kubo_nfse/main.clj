(ns kubo-nfse.main
  "Entrada: os processos `api` e `worker`, ou um comando de operação (ver `cli`)."
  (:require
   [clojure.string :as str]
   [clojure.tools.logging :as log]
   [kubo-nfse.cli :as cli]
   [kubo-nfse.config :as config]
   [kubo-nfse.platform.db.datasource :as datasource]
   [kubo-nfse.system :as system])
  (:gen-class))

(defn- run-process! [process]
  (let [config (config/load-config)
        system (system/start! process config)]
    (.addShutdownHook (Runtime/getRuntime)
                      (Thread. #(do (log/info "Encerrando" (name process))
                                    (system/stop! system))))
    (log/info "Processo" (name process) "iniciado em" (:environment config))))

(defn- run-command! [arguments]
  (cli/run! {:ds (datasource/create (:db (config/load-config)))} arguments))

(defn- show-usage! []
  (binding [*out* *err*]
    (println "Uso: kubo_nfse <comando>\n ")
    (println (str "  " (str/join "\n  " (concat ["api" "worker"] (cli/usage)))))))

(defn -main [& arguments]
  (try
    (cond
      (= ["api"] arguments)     (run-process! :api)
      (= ["worker"] arguments)  (run-process! :worker)
      (cli/command? arguments)  (do (run-command! arguments) (System/exit 0))
      :else                     (do (show-usage!) (System/exit 2)))
    (catch Exception e
      (log/error "Falha:" (or (ex-message e) (class e)))
      (System/exit 1))))
