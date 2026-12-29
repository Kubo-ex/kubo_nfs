(ns kubo-nfse.platform.http.handler-test
  (:require
   [clojure.data.json :as json]
   [clojure.string :as str]
   [clojure.test :refer [deftest is]]
   [kubo-nfse.platform.http.handler :as handler]))

(def ^:private app
  (handler/build [["/ok" {:get (constantly {:status 200 :body {:status "ok"}})}]
                  ["/falha" {:get (fn [_] (throw (ex-info "detalhe interno" {})))}]]))

(defn- request [method uri]
  (update (app {:request-method method :uri uri}) :body json/read-str :key-fn keyword))

(deftest json-response
  (let [response (request :get "/ok")]
    (is (= [200 {:status "ok"}] ((juxt :status :body) response)))
    (is (str/starts-with? (get-in response [:headers "Content-Type"]) "application/json"))))

(deftest unknown-routes-use-the-error-format
  (let [response (request :get "/nada")]
    (is (= 404 (:status response)))
    (is (= "not_found" (get-in response [:body :error :code]))))
  (is (= 405 (:status (request :post "/ok")))))

(deftest unexpected-errors-do-not-leak-details
  (let [response (request :get "/falha")]
    (is (= 500 (:status response)))
    (is (not (str/includes? (pr-str response) "detalhe interno")))))
