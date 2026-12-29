(ns kubo-nfse.platform.crypto.pkcs12
  (:require
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.io ByteArrayInputStream IOException)
   (java.security GeneralSecurityException KeyStore UnrecoverableKeyException)))

(defn- load-store ^KeyStore [^bytes pfx ^chars password]
  (doto (KeyStore/getInstance "PKCS12")
    (.load (ByteArrayInputStream. pfx) password)))

(defn read-pfx
  "Abre um arquivo PKCS#12 (.pfx). Devolve {:ok {:private-key Secret :chain [X509Certificate…]}},
  com o certificado do titular em primeiro na cadeia, ou {:error {:code …}}."
  [pfx ^chars password]
  (try
    (let [store   (load-store pfx password)
          aliases (filterv #(.isKeyEntry store %) (enumeration-seq (.aliases store)))]
      (if (not= 1 (count aliases))
        {:error {:code (if (empty? aliases) :no-private-key :many-private-keys)}}
        {:ok {:private-key (secret/secret (.getKey store (first aliases) password))
              :chain       (vec (.getCertificateChain store (first aliases)))}}))
    (catch IOException e
      {:error {:code (if (instance? UnrecoverableKeyException (ex-cause e)) :wrong-password :unreadable-file)}})
    (catch GeneralSecurityException _
      {:error {:code :unreadable-file}})))
