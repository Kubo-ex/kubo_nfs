(ns kubo-nfse.platform.db.datasource
  (:require
   [kubo-nfse.platform.secret :as secret]
   [next.jdbc :as jdbc]))

(defn create
  "Timeouts em segundos: evitam threads presas quando o banco não responde."
  [{:keys [jdbc-url user password]}]
  (jdbc/get-datasource {:jdbcUrl        jdbc-url
                        :user           user
                        :password       (secret/reveal password)
                        :connectTimeout 5
                        :socketTimeout  30}))
