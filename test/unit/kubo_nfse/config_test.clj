(ns kubo-nfse.config-test
  (:require
   [clojure.java.io :as io]
   [clojure.pprint :as pprint]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [kubo-nfse.config :as config]
   [kubo-nfse.platform.secret :as secret]))

(def ^:private text (slurp (io/resource "config.edn")))

(defn- error-message [env]
  (try
    (config/parse text env)
    nil
    (catch clojure.lang.ExceptionInfo e (ex-message e))))

(deftest defaults
  (let [c (config/parse text {"DB_PASSWORD" "s3nha"})]
    (is (= "homologation" (:environment c)) "produção nunca é o padrão")
    (is (= "127.0.0.1" (get-in c [:http :host])))
    (is (= "s3nha" (secret/reveal (get-in c [:db :password]))))))

(deftest environment-overrides
  (let [c (config/parse text {"DB_PASSWORD"           "x"
                              "KUBO_NFSE_ENVIRONMENT" "production"
                              "HTTP_PORT"             "9000"})]
    (is (= "production" (:environment c)))
    (is (= 9000 (get-in c [:http :port])))))

(deftest rejects-invalid-config
  (testing "senha ausente ou vazia"
    (is (str/includes? (error-message {}) "DB_PASSWORD"))
    (is (str/includes? (error-message {"DB_PASSWORD" " "}) "DB_PASSWORD")))
  (testing "ambiente desconhecido"
    (is (some? (error-message {"DB_PASSWORD" "x" "KUBO_NFSE_ENVIRONMENT" "prod"}))))
  (testing "porta que não é número"
    (is (str/includes? (error-message {"DB_PASSWORD" "x" "HTTP_PORT" "abc"}) "HTTP_PORT"))))

(deftest secrets-from-files
  (let [file (doto (java.io.File/createTempFile "kubo" "secret") .deleteOnExit)
        password #(secret/reveal (get-in (config/parse text %) [:db :password]))]
    (spit file "do-arquivo\n")
    (is (= "do-arquivo" (password {"DB_PASSWORD_FILE" (str file)})))
    (is (= "direta" (password {"DB_PASSWORD_FILE" (str file) "DB_PASSWORD" "direta"})))
    (is (str/includes? (error-message {"DB_PASSWORD_FILE" "/nao/existe"}) "DB_PASSWORD_FILE"))))

(deftest secrets-are-never-printed
  (let [c (config/parse text {"DB_PASSWORD" "s3nha"})]
    (doseq [printed [(pr-str c) (str c) (with-out-str (pprint/pprint c))]]
      (is (not (str/includes? printed "s3nha")))))
  (is (not (str/includes? (error-message {"DB_PASSWORD" "s3nha" "KUBO_NFSE_ENVIRONMENT" "prod"})
                          "s3nha"))))
