(ns kubo-nfse.platform.http.wrap-json-body-test
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is]]
   [kubo-nfse.platform.http.wrap-json-body :refer [wrap-json-body]]))

(defn- send-body
  ([body] (send-body body "application/json; charset=utf-8"))
  ([^String body content-type]
   ((wrap-json-body (fn [request] {:status 200 :json (:json request)}))
    {:request-method :post
     :headers        {"content-type" content-type}
     :body           (io/input-stream (.getBytes body "UTF-8"))})))

(deftest reads-objects
  (is (= {:legal-name "Padaria São João" :valor 10.10M}
         (:json (send-body "{\"legal_name\":\"Padaria São João\",\"valor\":10.10}")))))

(deftest rejects-other-bodies
  (is (= [400 400 400 400]
         (map (comp :status send-body) ["" "{" "[1]" "null"])))
  (is (= 400 (:status (send-body (str/join (repeat 500000 "["))))) "aninhamento excessivo")
  (is (= 415 (:status (send-body "{}" "text/plain"))))
  (is (= 415 (:status (send-body "{}" nil))))
  (is (= 413 (:status (send-body (str "{\"a\":\"" (str/join (repeat (* 1024 1024) "x")) "\"}"))))))

(deftest ignores-the-body-of-reads
  (is (= {:status 200} ((wrap-json-body (constantly {:status 200})) {:request-method :get}))))
