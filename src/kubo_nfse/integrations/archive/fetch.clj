(ns kubo-nfse.integrations.archive.fetch
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.integrations.archive.object-key :as object-key]
   [kubo-nfse.integrations.archive.object-store :as object-store]
   [kubo-nfse.platform.crypto.sha256 :as sha256]))

(defn fetch
  "Conteúdo cifrado guardado no R2, conferido pelo hash. Erros: `:archive-unavailable`, que pode
  passar sozinho; `:object-missing` e `:object-corrupted`, que não."
  [store {:keys [environment object-hash]}]
  (let [{:keys [status body]} (when store
                                (object-store/request! store {:method      "GET"
                                                              :environment environment
                                                              :key         (object-key/build object-hash)}))]
    (cond
      (and (= 200 status) (= object-hash (sha256/hex body))) {:ok body}
      (= 200 status)                                           {:error {:code :object-corrupted}}
      (= 404 status)                                           {:error {:code :object-missing}}
      :else
      (do (when status (log/error "O R2 recusou a leitura com status" status))
          {:error {:code :archive-unavailable}}))))
