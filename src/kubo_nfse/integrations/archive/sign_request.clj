(ns kubo-nfse.integrations.archive.sign-request
  "Assinatura AWS Signature V4, usada pelo R2 e por todo armazenamento compatível com S3."
  (:require
   [clojure.string :as str]
   [kubo-nfse.platform.crypto.sha256 :as sha256]
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.net URI)
   (java.nio.charset StandardCharsets)
   (java.time Instant ZoneOffset)
   (java.time.format DateTimeFormatter)
   (java.util HexFormat)
   (javax.crypto Mac)
   (javax.crypto.spec SecretKeySpec)))

(def ^:private timestamp-format
  (.withZone (DateTimeFormatter/ofPattern "yyyyMMdd'T'HHmmss'Z'") ZoneOffset/UTC))

(defn- utf-8 ^bytes [^String text]
  (.getBytes text StandardCharsets/UTF_8))

(defn- hmac ^bytes [^bytes key text]
  (.doFinal (doto (Mac/getInstance "HmacSHA256") (.init (SecretKeySpec. key "HmacSHA256")))
            (utf-8 text)))

(defn- signing-key [secret-access-key date region]
  (reduce hmac (utf-8 (str "AWS4" (secret/reveal secret-access-key))) [date region "s3" "aws4_request"]))

(defn sign-request
  "Cabeçalhos a enviar, com a assinatura. `headers`: nomes em minúsculas, sem `host`, que o cliente
  HTTP envia sozinho. A URL não pode ter parâmetros."
  [{:keys [access-key-id secret-access-key region]} {:keys [method ^URI uri headers ^bytes body ^Instant instant]}]
  (let [timestamp    (.format ^DateTimeFormatter timestamp-format instant)
        date         (subs timestamp 0 8)
        body-hash    (sha256/hex (or body (byte-array 0)))
        headers      (assoc headers "x-amz-content-sha256" body-hash "x-amz-date" timestamp)
        signed       (into (sorted-map) (assoc headers "host" (.getRawAuthority uri)))
        signed-names (str/join ";" (keys signed))
        canonical    (str/join "\n" (concat [method (.getRawPath uri) ""]
                                            (map (fn [[k v]] (str k ":" (str/trim v))) signed)
                                            ["" signed-names body-hash]))
        scope        (str/join "/" [date region "s3" "aws4_request"])
        text         (str/join "\n" ["AWS4-HMAC-SHA256" timestamp scope (sha256/hex (utf-8 canonical))])
        signature    (.formatHex (HexFormat/of) (hmac (signing-key secret-access-key date region) text))]
    (assoc headers "authorization" (str "AWS4-HMAC-SHA256 Credential=" access-key-id "/" scope
                                        ",SignedHeaders=" signed-names
                                        ",Signature=" signature))))
