(ns kubo-nfse.platform.crypto.sealed-box
  "Cifra com a chave pública; só quem tem a privada abre. RSA-OAEP protege uma chave AES nova a
  cada uso, que cifra o conteúdo. Formato: tamanho da chave cifrada (2 bytes) + chave + conteúdo."
  (:require
   [kubo-nfse.platform.crypto.aes-gcm :as aes-gcm])
  (:import
   (java.nio ByteBuffer)
   (java.security Key PrivateKey PublicKey)
   (java.security.spec MGF1ParameterSpec)
   (java.util Arrays)
   (javax.crypto Cipher)
   (javax.crypto.spec OAEPParameterSpec PSource$PSpecified)))

(def ^:private oaep
  (OAEPParameterSpec. "SHA-256" "MGF1" MGF1ParameterSpec/SHA256 PSource$PSpecified/DEFAULT))

(defn- rsa ^bytes [mode ^Key key ^bytes bytes]
  (.doFinal (doto (Cipher/getInstance "RSA/ECB/OAEPPadding")
              (.init (int mode) key ^OAEPParameterSpec oaep))
            bytes))

(defn seal ^bytes [^PublicKey public-key context plaintext]
  (let [key         (aes-gcm/random-bytes 32)
        wrapped-key (rsa Cipher/ENCRYPT_MODE public-key key)
        content     (aes-gcm/encrypt key context plaintext)]
    (Arrays/fill key (byte 0))
    (.array (doto (ByteBuffer/allocate (+ 2 (alength wrapped-key) (alength content)))
              (.putShort (short (alength wrapped-key)))
              (.put wrapped-key)
              (.put content)))))

(defn open
  "Lança GeneralSecurityException se não for possível abrir."
  ^bytes [^PrivateKey private-key context ^bytes box]
  (let [buffer      (ByteBuffer/wrap box)
        wrapped-key (byte-array (.getShort buffer))
        _           (.get buffer wrapped-key)
        content     (byte-array (.remaining buffer))]
    (.get buffer content)
    (let [key (rsa Cipher/DECRYPT_MODE private-key wrapped-key)]
      (try
        (aes-gcm/decrypt key context content)
        (finally (Arrays/fill key (byte 0)))))))
