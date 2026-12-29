(ns kubo-nfse.modules.events.domain.signature
  (:import
   (java.nio.charset StandardCharsets)
   (java.util HexFormat)
   (javax.crypto Mac)
   (javax.crypto.spec SecretKeySpec)))

(defn sign
  "Valor de `Kubo-Signature`: HMAC-SHA256 de `timestamp.corpo`. O horário entra na conta para que uma
  entrega antiga não possa ser reenviada por terceiros. `v1` permite trocar o algoritmo depois."
  [^String secret timestamp body]
  (let [mac (doto (Mac/getInstance "HmacSHA256")
              (.init (SecretKeySpec. (.getBytes secret StandardCharsets/UTF_8) "HmacSHA256")))]
    (str "v1=" (.formatHex (HexFormat/of)
                           (.doFinal mac (.getBytes (str timestamp "." body) StandardCharsets/UTF_8))))))
