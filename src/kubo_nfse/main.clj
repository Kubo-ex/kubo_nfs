(ns kubo-nfse.main
  "Entrada: os processos `api` e `worker`, ou um comando de instalação. O uso do serviço é todo pela API."
  (:require
   [clojure.string :as str]
   [clojure.tools.logging :as log]
   [kubo-nfse.config :as config]
   [kubo-nfse.key-files :as key-files]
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
    (log/info "Processo" (name process) "iniciado")))

(defn- migrate! []
  (migrate/migrate! (datasource/create (:db (config/load-config))))
  (println "Migrações aplicadas"))

(defn- generate-keys! [directory]
  (doseq [file (key-files/create! directory)]
    (println "Criado" (str file)))
  (println "Guarde uma cópia de .env.worker fora do servidor: sem ela, os certificados e os XMLs não abrem."))

(defn- show-usage! []
  (binding [*out* *err*]
    (println "Uso: kubo_nfse <comando>\n ")
    (println (str "  " (str/join "\n  " ["api" "worker" "migrate" "generate-keys <pasta>" "add-missing-keys <pasta>"])))))

(defn -main [& arguments]
  (try
    (cond
      (= ["api"] arguments)     (run-process! :api)
      (= ["worker"] arguments)  (run-process! :worker)
      (= ["migrate"] arguments) (do (migrate!) (System/exit 0))
      (and (= "generate-keys" (first arguments)) (= 2 (count arguments)))
      (generate-keys! (second arguments))

      (and (= "add-missing-keys" (first arguments)) (= 2 (count arguments)))
      (doseq [added (key-files/add-missing-keys! (second arguments))]
        (println "Acrescentada" added))

      :else                     (do (show-usage!) (System/exit 2)))
    (catch Exception e
      (log/error "Falha:" (or (ex-message e) (class e)))
      (System/exit 1))))
