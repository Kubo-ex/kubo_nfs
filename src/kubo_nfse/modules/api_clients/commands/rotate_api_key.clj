(ns kubo-nfse.modules.api-clients.commands.rotate-api-key
  (:require
   [kubo-nfse.platform.crypto.api-key :as api-key]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.secret :as secret]))

(defn execute
  "Troca a chave de um cliente ativo. A anterior deixa de valer na hora."
  [{:keys [ds]} {:keys [api-client-id]}]
  (let [key (api-key/generate)]
    (if (seq (query/run! ds {:update    :api-clients
                             :set       {:api-key-hash (api-key/digest (secret/reveal key))}
                             :where     [:and [:= :id api-client-id] [:= :disabled-at nil]]
                             :returning [:id]}))
      {:ok {:id api-client-id :api-key key}}
      {:error {:code :api-client-not-found}})))
