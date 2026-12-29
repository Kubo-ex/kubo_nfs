(ns kubo-nfse.cli
  "Comandos de operação, executados no servidor por quem o administra."
  (:refer-clojure :exclude [run!])
  (:require
   [kubo-nfse.modules.api-clients.commands.disable-client :as disable-client]
   [kubo-nfse.modules.api-clients.commands.register-client :as register-client]
   [kubo-nfse.modules.api-clients.commands.rotate-api-key :as rotate-api-key]
   [kubo-nfse.platform.db.migrate :as migrate]
   [kubo-nfse.platform.secret :as secret]))

(defn- show-key [{:keys [id api-key]}]
  (println "Cliente:" (str id))
  (println "Chave:  " (secret/reveal api-key))
  (println "Guarde a chave agora: ela não será mostrada de novo."))

(def ^:private commands
  "Nome → [argumento, função de deps e argumento, função que mostra o resultado]"
  {"migrate"           [nil (fn [{:keys [ds]} _] (migrate/migrate! ds) {:ok {}})
                        (fn [_] (println "Migrações aplicadas"))]
   "create-client"     ["<nome>" #(register-client/execute %1 {:name %2}) show-key]
   "rotate-client-key" ["<id>" #(rotate-api-key/execute %1 {:api-client-id (parse-uuid %2)}) show-key]
   "disable-client"    ["<id>" #(disable-client/execute %1 {:api-client-id (parse-uuid %2)})
                        #(println "Cliente desativado:" (str (:id %)))]})

(defn usage []
  (for [[command [argument]] (sort-by key commands)]
    (cond-> command argument (str " " argument))))

(defn command?
  "Verdadeiro se os argumentos formam um comando conhecido e completo."
  [[command & arguments]]
  (when-let [[argument] (get commands command)]
    (= (count arguments) (if argument 1 0))))

(defn run!
  "Executa e mostra o resultado. Lança exceção se o comando devolver erro."
  [deps [command argument]]
  (let [[_ execute show] (get commands command)
        {:keys [ok error]} (execute deps argument)]
    (when error
      (throw (ex-info (str "Comando recusado: " (pr-str error)) {})))
    (show ok)))
