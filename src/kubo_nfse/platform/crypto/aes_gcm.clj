(ns kubo-nfse.platform.crypto.aes-gcm
  "AES-256-GCM. O resultado é nonce (12 bytes) + texto cifrado + tag. O contexto não é secreto,
  mas precisa ser o mesmo ao abrir: impede trocar um texto cifrado de lugar."
  (:import
   (java.nio.charset StandardCharsets)
   (java.security SecureRandom)
   (javax.crypto Cipher)
   (javax.crypto.spec GCMParameterSpec SecretKeySpec)))

(def ^:private nonce-length 12)
(def ^:private random (SecureRandom.))

(defn random-bytes ^bytes [length]
  (let [bytes (byte-array length)]
    (.nextBytes ^SecureRandom random bytes)
    bytes))

(defn- cipher ^Cipher [mode ^bytes key ^bytes nonce ^String context]
  (doto (Cipher/getInstance "AES/GCM/NoPadding")
    (.init (int mode) (SecretKeySpec. key "AES") (GCMParameterSpec. 128 nonce))
    (.updateAAD (.getBytes context StandardCharsets/UTF_8))))

(defn encrypt ^bytes [key context ^bytes plaintext]
  (let [nonce (random-bytes nonce-length)]
    (byte-array (concat nonce (.doFinal (cipher Cipher/ENCRYPT_MODE key nonce context) plaintext)))))

(defn decrypt
  "Lança AEADBadTagException se a chave, o contexto ou o conteúdo não conferirem."
  ^bytes [key context ^bytes encrypted]
  (let [nonce (java.util.Arrays/copyOf encrypted (int nonce-length))]
    (.doFinal (cipher Cipher/DECRYPT_MODE key nonce context)
              encrypted nonce-length (- (alength encrypted) nonce-length))))
