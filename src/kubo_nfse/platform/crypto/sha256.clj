(ns kubo-nfse.platform.crypto.sha256
  (:import
   (java.security MessageDigest)
   (java.util HexFormat)))

(defn hex
  "SHA-256 em hexadecimal, com letras minúsculas."
  ^String [^bytes content]
  (.formatHex (HexFormat/of) (.digest (MessageDigest/getInstance "SHA-256") content)))
