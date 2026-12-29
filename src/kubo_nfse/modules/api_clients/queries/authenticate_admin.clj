(ns kubo-nfse.modules.api-clients.queries.authenticate-admin
  (:require
   [kubo-nfse.platform.crypto.api-key :as api-key]
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.security MessageDigest)))

(defn execute
  "Confere a chave do administrador. Compara os hashes em tempo constante. Sem chave configurada,
  ninguém é administrador."
  [{:keys [admin-api-key]} {:keys [api-key]}]
  (if (and admin-api-key
           (MessageDigest/isEqual (api-key/digest (secret/reveal admin-api-key)) (api-key/digest api-key)))
    {:ok {}}
    {:error {:code :unauthenticated}}))
