(ns kubo-nfse.integrations.archive.upload
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.integrations.archive.fetch :refer [fetch]]
   [kubo-nfse.integrations.archive.object-key :as object-key]
   [kubo-nfse.integrations.archive.object-store :as object-store]))

(defn upload!
  "Envia o conteúdo cifrado e o lê de volta. Só devolve :ok se o R2 tem exatamente o que foi enviado,
  porque depois disso a cópia do banco é apagada. Seguro se repetido: nunca sobrescreve."
  [store {:keys [environment object-hash content] :as xml}]
  (let [{:keys [status]} (object-store/request! store {:method      "PUT"
                                                       :environment environment
                                                       :key         (object-key/build object-hash)
                                                       :headers     {"if-none-match" "*"
                                                                     "content-type"  "application/octet-stream"}
                                                       :body        content})]
    (cond
      ;; 412: já existe; 409: barrado pelo bloqueio do bucket. A leitura diz se está certo.
      (contains? #{200 409 412} status) (fetch store xml)
      :else
      (do (when status (log/error "O R2 recusou a gravação com status" status))
          {:error {:code :archive-unavailable}}))))
