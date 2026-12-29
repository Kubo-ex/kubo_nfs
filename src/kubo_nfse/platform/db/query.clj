(ns kubo-nfse.platform.db.query
  (:refer-clojure :exclude [run!])
  (:require
   [honey.sql :as sql]
   [next.jdbc :as jdbc]
   [next.jdbc.result-set :as rs]))

(defn run!
  "Executa um mapa HoneySQL (leitura ou escrita) e devolve as linhas com chaves kebab-case."
  [connectable statement]
  (jdbc/execute! connectable (sql/format statement)
                 {:builder-fn rs/as-unqualified-kebab-maps}))
