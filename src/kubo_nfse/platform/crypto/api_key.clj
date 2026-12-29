(ns kubo-nfse.platform.crypto.api-key
  "Chaves de API: 256 bits aleatórios. Só o hash é guardado."
  (:require
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.nio.charset StandardCharsets)
   (java.security MessageDigest SecureRandom)
   (java.util Base64)))

(def ^:private random (SecureRandom.))

(defn generate
  "Devolve um Secret. O prefixo ajuda a encontrar chaves vazadas em código e logs."
  []
  (let [bytes (byte-array 32)]
    (.nextBytes ^SecureRandom random bytes)
    (secret/secret (str "kubo_nfse_" (.encodeToString (.withoutPadding (Base64/getUrlEncoder)) bytes)))))

(defn digest
  "SHA-256 basta: a chave é aleatória e longa, então não há dicionário a testar."
  ^bytes [^String api-key]
  (.digest (MessageDigest/getInstance "SHA-256")
           (.getBytes api-key StandardCharsets/UTF_8)))
