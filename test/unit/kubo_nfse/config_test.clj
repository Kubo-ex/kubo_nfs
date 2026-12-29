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
    (is (= "127.0.0.1" (get-in c [:http :host])))
    (is (= "s3nha" (secret/reveal (get-in c [:db :password]))))))

(deftest environment-overrides
  (let [c (config/parse text {"DB_PASSWORD" "x" "HTTP_PORT" "9000"})]
    (is (= 9000 (get-in c [:http :port])))))

(deftest rejects-invalid-config
  (testing "senha ausente ou vazia"
    (is (str/includes? (error-message {}) "DB_PASSWORD"))
    (is (str/includes? (error-message {"DB_PASSWORD" " "}) "DB_PASSWORD")))
  (testing "endereço do banco que não é PostgreSQL"
    (is (some? (error-message {"DB_PASSWORD" "x" "DB_URL" "jdbc:h2:mem"}))))
  (testing "porta que não é número"
    (is (str/includes? (error-message {"DB_PASSWORD" "x" "HTTP_PORT" "abc"}) "HTTP_PORT"))))

(deftest flags
  (let [allowed? #(get-in (config/parse text (merge {"DB_PASSWORD" "x"} %)) [:webhooks :private-network-allowed?])]
    (is (= [false false true] (map allowed? [{} {"WEBHOOK_ALLOW_PRIVATE_NETWORK" "false"} {"WEBHOOK_ALLOW_PRIVATE_NETWORK" "true"}])))
    (is (str/includes? (error-message {"DB_PASSWORD" "x" "WEBHOOK_ALLOW_PRIVATE_NETWORK" "sim"}) "true ou false"))))

(deftest admin-key
  (is (nil? (get-in (config/parse text {"DB_PASSWORD" "x"}) [:admin :api-key])) "opcional")
  (let [message (error-message {"DB_PASSWORD" "x" "ADMIN_API_KEY" "curta"})]
    (is (str/includes? message "32 caracteres"))
    (is (not (str/includes? message "curta")))))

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
  (is (not (str/includes? (error-message {"DB_PASSWORD" "s3nha" "HTTP_PORT" "99999"})
                          "s3nha"))))
