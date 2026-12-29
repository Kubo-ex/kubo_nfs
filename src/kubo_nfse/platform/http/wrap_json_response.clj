(ns kubo-nfse.platform.http.wrap-json-response
  (:require
   [clojure.data.json :as json]
   [clojure.string :as str]))

(defn- json-key [k]
  (if (keyword? k)
    (str/replace (name k) "-" "_")
    (str k)))

(defn wrap-json-response
  "Serializa em JSON as respostas cujo corpo é uma coleção. Chaves viram snake_case."
  [handler]
  (fn [request]
    (let [response (handler request)]
      (if (coll? (:body response))
        (-> response
            (update :body json/write-str :key-fn json-key :escape-unicode false)
            (assoc-in [:headers "Content-Type"] "application/json; charset=utf-8"))
        response))))
