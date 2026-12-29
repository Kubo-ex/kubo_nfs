(ns kubo-nfse.platform.queue.execute-job
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.platform.queue.backoff :as backoff]
   [kubo-nfse.platform.queue.finish :as finish]))

(def ^:private max-error-length 1000)

(defn- describe [message]
  (let [message (str message)]
    (subs message 0 (min max-error-length (count message)))))

(defn- attempt
  "Executa o tratador. Qualquer falha vira `{:error …}`."
  [handler job]
  (try
    (handler job)
    (catch Throwable t
      (log/error t "Exceção no job" (:id job) (:kind job))
      {:error {:code :exception :message (str (.getName (class t)) ": " (ex-message t))}})))

(defn execute!
  "Executa um job reservado e registra o resultado.

  O tratador recebe o job e devolve o resultado de um comando:
  - `{:ok …}`: concluído;
  - `{:error {…}}` ou exceção: nova tentativa, até o limite do job;
  - `{:error {:permanent? true …}}`: encerrado sem nova tentativa.

  A entrega é \"pelo menos uma vez\": o tratador precisa ser seguro se repetido."
  [ds handler {:keys [id kind attempts max-attempts] :as job}]
  (let [{:keys [error] :as result} (attempt handler job)
        message (when error (describe (or (:message error) (:code error))))
        held?   (cond
                  (contains? result :ok)
                  (finish/succeed! ds job)

                  (nil? error)
                  (finish/bury! ds job "O tratador não devolveu :ok nem :error")

                  (or (:permanent? error) (>= attempts max-attempts))
                  (do (log/error "Job encerrado sem sucesso" id kind message)
                      (finish/bury! ds job message))

                  :else
                  (finish/retry! ds job message (backoff/delay-ms attempts (rand))))]
    (when-not held?
      (log/warn "Job" id kind "já não pertencia a este worker; resultado ignorado"))))
