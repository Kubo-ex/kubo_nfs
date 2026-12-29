(ns kubo-nfse.integrations.archive.sign-request-test
  "Exemplos publicados na documentação da AWS (Signature V4, cabeçalho Authorization), com as
  credenciais fictícias de lá."
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is]]
   [kubo-nfse.integrations.archive.sign-request :refer [sign-request]]
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.net URI)
   (java.time Instant)))

(defn- signature [request]
  (-> (sign-request {:access-key-id     "AKIAIOSFODNN7EXAMPLE"
                     :secret-access-key (secret/secret "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY")
                     :region            "us-east-1"}
                    (assoc request :instant (Instant/parse "2013-05-24T00:00:00Z")))
      (get "authorization")
      (str/split #"Signature=")
      second))

(deftest aws-examples
  (is (= "f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41"
         (signature {:method "GET" :uri (URI. "https://examplebucket.s3.amazonaws.com/test.txt") :headers {"range" "bytes=0-9"}})))
  (is (= "98ad721746da40c64f1a55b78f14c238d841ea1380cd77a1b5971af0ece108bd"
         (signature {:method  "PUT"
                     :uri     (URI. "https://examplebucket.s3.amazonaws.com/test%24file.text")
                     :headers {"date" "Fri, 24 May 2013 00:00:00 GMT" "x-amz-storage-class" "REDUCED_REDUNDANCY"}
                     :body    (.getBytes "Welcome to Amazon S3.")}))))
