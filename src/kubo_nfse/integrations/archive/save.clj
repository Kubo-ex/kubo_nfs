(ns kubo-nfse.integrations.archive.save
  (:require
   [kubo-nfse.integrations.archive.context :as context]
   [kubo-nfse.integrations.archive.schedule :refer [schedule!]]
   [kubo-nfse.platform.crypto.aes-gcm :as aes-gcm]
   [kubo-nfse.platform.crypto.sha256 :as sha256]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.gzip :as gzip]
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.util Arrays)))

(defn save!
  "Guarda um XML, cifrado com uma chave só dele, e agenda o envio ao R2 após `delay-ms`. Use a
  transação que grava o resultado: o XML existe se, e só se, o resultado existir. Devolve o id."
  [tx {:keys [keyring]} {:keys [taxpayer-id environment ^bytes xml delay-ms] :or {delay-ms 0}}]
  (let [{:keys [current keys]} (secret/reveal keyring)
        dek     (aes-gcm/random-bytes 32)
        row     {:id (random-uuid) :taxpayer-id taxpayer-id :xml-hash (sha256/hex xml) :key-id current}
        content (aes-gcm/encrypt dek (context/build row "content") (gzip/compress xml))
        dek-enc (aes-gcm/encrypt (keys current) (context/build row "dek") dek)]
    (Arrays/fill dek (byte 0))
    (query/run! tx {:insert-into :archived-xmls
                    :values      [(assoc row
                                         :environment   environment
                                         :size-bytes    (alength xml)
                                         :dek-enc       dek-enc
                                         :object-hash (sha256/hex content)
                                         :content       content)]})
    (schedule! tx (:id row) delay-ms)
    (:id row)))
