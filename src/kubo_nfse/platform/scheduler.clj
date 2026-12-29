(ns kubo-nfse.platform.scheduler
  "Execução periódica de uma tarefa em uma thread própria."
  (:require
   [clojure.tools.logging :as log])
  (:import
   (java.util.concurrent Executors ScheduledExecutorService TimeUnit)))

(defn start!
  "Executa `task` a cada `interval-ms`. Uma falha é registrada e não interrompe as próximas."
  ^ScheduledExecutorService [description interval-ms task]
  (doto (Executors/newSingleThreadScheduledExecutor)
    (.scheduleWithFixedDelay
     (fn []
       (try
         (task)
         (catch Exception e
           (log/error e "Falha na tarefa periódica:" description))))
     interval-ms interval-ms TimeUnit/MILLISECONDS)))

(defn stop! [^ScheduledExecutorService executor]
  (.shutdown executor)
  (when-not (.awaitTermination executor 5 TimeUnit/SECONDS)
    (.shutdownNow executor)))
