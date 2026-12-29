(ns kubo-nfse.integrations.vault.store
  (:require
   [kubo-nfse.integrations.vault.context :as context]
   [kubo-nfse.platform.crypto.aes-gcm :as aes-gcm]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.util Arrays)))

(defn store!
  "Guarda o .pfx e a senha de um certificado, cifrados com uma chave só dele, que por sua vez é
  cifrada pela chave mestra atual. Use a conexão da transação que ativa o certificado."
  [tx keyring {:keys [certificate-id pfx password]}]
  (let [{:keys [current keys]} (secret/reveal keyring)
        dek     (aes-gcm/random-bytes 32)
        encrypt #(aes-gcm/encrypt %1 (context/build certificate-id current %2) %3)]
    (try
      (query/run! tx {:insert-into :certificate-secrets
                      :values      [{:certificate-id certificate-id
                                     :key-id         current
                                     :dek-enc        (encrypt (keys current) "dek" dek)
                                     :pfx-enc        (encrypt dek "pfx" pfx)
                                     :password-enc   (encrypt dek "password" password)}]})
      (finally (Arrays/fill dek (byte 0))))))
