(ns kubo-nfse.platform.gzip
  (:import
   (java.io ByteArrayInputStream ByteArrayOutputStream IOException)
   (java.util.zip GZIPInputStream GZIPOutputStream)))

(defn compress ^bytes [^bytes content]
  (let [output (ByteArrayOutputStream.)]
    (with-open [gzip (GZIPOutputStream. output)]
      (.write gzip content))
    (.toByteArray output)))

(defn decompress
  "Devolve nil se o conteúdo for inválido, vazio ou passar de `max-bytes` depois de aberto."
  ^bytes [^bytes compressed max-bytes]
  (try
    (with-open [gzip (GZIPInputStream. (ByteArrayInputStream. compressed))]
      (let [content (.readNBytes gzip (inc max-bytes))]
        (when (<= 1 (alength content) max-bytes) content)))
    (catch IOException _ nil)))
