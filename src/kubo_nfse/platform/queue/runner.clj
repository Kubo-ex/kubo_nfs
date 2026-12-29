(ns kubo-nfse.platform.queue.runner
  "Laço que reserva jobs e os executa em paralelo, até `concurrency` por vez.
  Só uma thread consulta o banco, qualquer que seja o paralelismo."
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.platform.queue.claim :as claim]
   [kubo-nfse.platform.queue.execute-job :as execute-job])
  (:import
   (java.util.concurrent CountDownLatch ExecutorService Executors Semaphore TimeUnit)))

(defn- run-job! [ds handlers ^Semaphore slots job]
  (try
    (execute-job/execute! ds (get handlers (:kind job)) job)
    (catch Throwable t
      ;; O resultado não foi gravado: o job será recuperado após o tempo limite.
      (log/error t "Falha ao registrar o resultado do job" (:id job)))
    (finally
      (.release slots))))

(defn- dispatch!
  "Reserva jobs para as `free` vagas já adquiridas. Devolve quantos começaram."
  [ds {:keys [queue handlers worker-id]} ^ExecutorService executor ^Semaphore slots free]
  (let [started (volatile! 0)]
    (try
      (doseq [job (claim/claim! ds {:queue     queue
                                    :kinds     (keys handlers)
                                    :worker-id worker-id
                                    :limit     free})]
        (.execute executor #(run-job! ds handlers slots job))
        (vswap! started inc))
      (catch Exception e
        (log/error e "Falha ao buscar jobs na fila" queue))
      (finally
        (.release slots (int (- free @started)))))
    @started))

(defn start!
  "`handlers`: mapa de tipo de job para função que recebe o job. Ver `execute-job/execute!`."
  [ds {:keys [concurrency poll-interval-ms] :as options}]
  (let [slots      (Semaphore. concurrency)
        stopping   (CountDownLatch. 1)
        executor   (Executors/newVirtualThreadPerTaskExecutor)
        stopping?  #(zero? (.getCount stopping))
        dispatcher (Thread.
                    (fn []
                      (while (not (stopping?))
                        (when (.tryAcquire slots poll-interval-ms TimeUnit/MILLISECONDS)
                          (let [free (inc (.drainPermits slots))]
                            ;; Lote cheio: pode haver mais, então busca de novo sem esperar.
                            (when (< (long (dispatch! ds options executor slots free)) free)
                              (.await stopping poll-interval-ms TimeUnit/MILLISECONDS))))))
                    "queue-dispatcher")]
    (.start dispatcher)
    {:stopping stopping :dispatcher dispatcher :executor executor}))

(defn stop!
  "Para de reservar jobs e espera os que estão em execução, até `timeout-ms`."
  [{:keys [^CountDownLatch stopping ^Thread dispatcher ^ExecutorService executor]} timeout-ms]
  (.countDown stopping)
  (.join dispatcher)
  (.shutdown executor)
  (when-not (.awaitTermination executor timeout-ms TimeUnit/MILLISECONDS)
    (log/warn "Jobs interrompidos no encerramento; serão recuperados após o tempo limite")
    (.shutdownNow executor)))
