(ns kubo-nfse.platform.http.wrap-environment-test
  (:require
   [clojure.test :refer [deftest is]]
   [kubo-nfse.platform.http.handler :as handler]
   [kubo-nfse.platform.http.wrap-environment :refer [wrap-environment]]))

(def ^:private app
  (handler/build [["/com" {:middleware [wrap-environment]
                           :get        (fn [request] {:status 200 :body {:environment (:environment request)}})}]]))

(defn- call [headers]
  (app {:request-method :get :uri "/com" :headers headers}))

(deftest environment-comes-from-the-header
  (doseq [environment ["homologation" "production"]]
    (is (= [200 (str "{\"environment\":\"" environment "\"}")]
           ((juxt :status :body) (call {"kubo-environment" environment}))))))

(deftest there-is-no-default
  (doseq [headers [{} {"kubo-environment" ""} {"kubo-environment" "prod"} {"kubo-environment" "PRODUCTION"}
                   {"kubo-environment" "production,homologation"}]]
    (is (= 400 (:status (call headers))) (pr-str headers))))
