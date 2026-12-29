(ns kubo-nfse.modules.api-clients.queries.authenticate
  (:require
   [kubo-nfse.platform.crypto.api-key :as api-key]
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Identifica o cliente ativo dono da chave. A busca é pelo hash, então o tempo de resposta
  não revela nada sobre as chaves existentes."
  [{:keys [ds]} {:keys [api-key]}]
  (if-let [[{:keys [id]}] (seq (query/run! ds {:select [:id]
                                               :from   [:api-clients]
                                               :where  [:and
                                                        [:= :api-key-hash (api-key/digest api-key)]
                                                        [:= :disabled-at nil]]}))]
    {:ok {:api-client-id id}}
    {:error {:code :unauthenticated}}))
