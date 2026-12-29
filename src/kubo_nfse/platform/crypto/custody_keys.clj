(ns kubo-nfse.platform.crypto.custody-keys
  "Chaves mestras dos certificados (ADR-0007) e dos XMLs (ADR-0009): geração e leitura da configuração. Os erros
  dizem qual variável corrigir, sem mostrar o valor."
  (:require
   [clojure.string :as str]
   [kubo-nfse.platform.crypto.aes-gcm :as aes-gcm]
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.security KeyFactory KeyPairGenerator)
   (java.security.spec PKCS8EncodedKeySpec X509EncodedKeySpec)
   (java.util Base64)))

(defn- encode [^bytes bytes]
  (.encodeToString (Base64/getEncoder) bytes))

(defn- decode ^bytes [^String text]
  (.decode (Base64/getDecoder) (str/trim text)))

(defn- parse [variable value parse-value]
  (when (nil? value)
    (throw (ex-info (str "Defina " variable " (crie as chaves com generate-keys)") {:variable variable})))
  (try
    (parse-value value)
    (catch Exception _
      ;; Sem a causa: ela poderia trazer parte da chave.
      (throw (ex-info (str variable " não tem uma chave válida") {:variable variable})))))

(defn generate-keks
  "Uma chave mestra nova, no formato da configuração. `kek-id` a identifica."
  [kek-id]
  (secret/secret (str kek-id ":" (encode (aes-gcm/random-bytes 32)))))

(defn generate
  "Chaves novas, já no formato da configuração. `kek-id` identifica a chave mestra."
  [kek-id]
  (let [pair (.generateKeyPair (doto (KeyPairGenerator/getInstance "RSA") (.initialize 3072)))]
    {:upload-public-key  (encode (.getEncoded (.getPublic pair)))
     :upload-private-key (secret/secret (encode (.getEncoded (.getPrivate pair))))
     :keks               (generate-keks kek-id)}))

(defn public-key [value]
  (parse "UPLOAD_PUBLIC_KEY" value
         #(.generatePublic (KeyFactory/getInstance "RSA") (X509EncodedKeySpec. (decode %)))))

(defn private-key [value]
  (parse "UPLOAD_PRIVATE_KEY" value
         #(secret/secret (.generatePrivate (KeyFactory/getInstance "RSA")
                                           (PKCS8EncodedKeySpec. (decode (secret/reveal %)))))))

(defn- kek [text]
  (let [[_ id key] (re-matches #"([A-Za-z0-9_-]{1,40}):(\S+)" (str/trim text))
        key        (decode key)]
    (when (not= 32 (alength key))
      (throw (IllegalArgumentException.)))
    [id key]))

(defn keyring
  "Secret com {:current id :keys {id bytes}}. A primeira chave cifra; as outras só abrem."
  [variable value]
  (parse variable value
         (fn [value]
           (let [keks (mapv kek (str/split (secret/reveal value) #","))]
             (when-not (apply distinct? (map first keks))
               (throw (IllegalArgumentException.)))
             (secret/secret {:current (ffirst keks) :keys (into {} keks)})))))
