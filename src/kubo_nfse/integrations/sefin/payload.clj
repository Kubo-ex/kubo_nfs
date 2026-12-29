(ns kubo-nfse.integrations.sefin.payload
  "XMLs trafegam comprimidos (gzip) e em base64 dentro do JSON."
  (:import
   (java.io ByteArrayInputStream ByteArrayOutputStream IOException)
   (java.util Base64)
   (java.util.zip GZIPInputStream GZIPOutputStream)))

(def ^:private max-bytes
  "Muito acima de qualquer nota; protege a memória do worker."
  (* 10 1024 1024))

(defn encode ^String [^bytes xml]
  (let [output (ByteArrayOutputStream.)]
    (with-open [gzip (GZIPOutputStream. output)]
      (.write gzip xml))
    (.encodeToString (Base64/getEncoder) (.toByteArray output))))

(defn decode
  "Bytes do XML; nil se o conteúdo for inválido ou grande demais."
  ^bytes [text]
  (try
    (with-open [gzip (GZIPInputStream. (ByteArrayInputStream. (.decode (Base64/getDecoder) ^String text)))]
      (let [xml (.readNBytes gzip (inc max-bytes))]
        (when (<= 1 (alength xml) max-bytes) xml)))
    (catch IOException _ nil)
    (catch IllegalArgumentException _ nil)
    (catch NullPointerException _ nil)))
