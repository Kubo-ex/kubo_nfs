(ns kubo-nfse.integrations.archive.open
  (:require
   [kubo-nfse.integrations.archive.context :as context]
   [kubo-nfse.integrations.archive.fetch :refer [fetch]]
   [kubo-nfse.platform.crypto.aes-gcm :as aes-gcm]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.gzip :as gzip]
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.util Arrays)))

(defn- decrypt ^bytes [keyring {:keys [key-id dek-enc size-bytes] :as row} content]
  (let [kek (or (get-in (secret/reveal keyring) [:keys key-id])
                (throw (ex-info "Chave mestra ausente em XML_KEKS" {:key-id key-id})))
        dek (aes-gcm/decrypt kek (context/build row "dek") dek-enc)]
    (try
      (gzip/decompress (aes-gcm/decrypt dek (context/build row "content") content) size-bytes)
      (finally (Arrays/fill dek (byte 0))))))

(defn open
  "Bytes do XML original, do banco ou do R2, em {:ok …}. Erros: os de `fetch`. Lança exceção se o
  conteúdo não abrir: chave errada ou adulteração."
  [ds {:keys [keyring store]} xml-id]
  (let [[row]              (query/run! ds {:select [:*] :from :archived-xmls :where [:= :id xml-id]})
        {:keys [ok error]} (if-let [content (:content row)]
                             {:ok content}
                             (fetch store row))]
    (if error
      {:error error}
      {:ok (decrypt keyring row ok)})))
