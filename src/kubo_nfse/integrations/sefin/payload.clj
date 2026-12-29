(ns kubo-nfse.integrations.sefin.payload
  "XMLs trafegam comprimidos (gzip) e em base64 dentro do JSON."
  (:require
   [kubo-nfse.platform.gzip :as gzip])
  (:import
   (java.util Base64)))

(def ^:private max-bytes
  "Muito acima de qualquer nota; protege a memória do worker."
  (* 10 1024 1024))

(defn encode ^String [^bytes xml]
  (.encodeToString (Base64/getEncoder) (gzip/compress xml)))

(defn decode
  "Bytes do XML; nil se o conteúdo for inválido ou grande demais."
  ^bytes [text]
  (try
    (some-> ^String text (->> (.decode (Base64/getDecoder))) (gzip/decompress max-bytes))
    (catch IllegalArgumentException _ nil)))
