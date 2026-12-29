(ns kubo-nfse.modules.issuance.domain.layout
  "Convenções comuns aos documentos do leiaute 1.02."
  (:require
   [clojure.string :as str])
  (:import
   (java.time OffsetDateTime ZoneId)
   (java.time.format DateTimeFormatter)
   (java.util Date)))

(def namespace-uri "http://www.sped.fazenda.gov.br/nfse")

(def application
  "Vai em `verAplic` e ajuda a reconhecer as notas emitidas por nós."
  "kubo_nfse")

(def environment-code {"production" "1", "homologation" "2"})

(defn text [value]
  (str/trim (str/replace value #"\r\n?" "\n")))

(defn local-time
  "Instante do banco no horário de Brasília."
  ^OffsetDateTime [^Date date]
  (.toOffsetDateTime (.atZone (.toInstant date) (ZoneId/of "America/Sao_Paulo"))))

(def ^:private pattern (DateTimeFormatter/ofPattern "yyyy-MM-dd'T'HH:mm:ssxxx"))

(defn timestamp [^OffsetDateTime date-time]
  (.format date-time pattern))
