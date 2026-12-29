(ns kubo-nfse.platform.db.jsonb
  "Conversão entre dados Clojure e colunas jsonb."
  (:require
   [clojure.data.json :as json])
  (:import
   (org.postgresql.util PGobject)))

(defn encode
  "Expressão HoneySQL para gravar `data` em uma coluna jsonb."
  [data]
  [:cast (json/write-str data) :jsonb])

(defn decode
  "Decimais viram BigDecimal: valores monetários nunca passam por ponto flutuante."
  [^PGobject value]
  (json/read-str (.getValue value) :key-fn keyword :bigdec true))
