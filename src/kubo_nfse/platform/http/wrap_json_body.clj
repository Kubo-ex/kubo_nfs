(ns kubo-nfse.platform.http.wrap-json-body
  (:require
   [clojure.data.json :as json]
   [clojure.string :as str]
   [kubo-nfse.platform.http.error-response :as error-response])
  (:import
   (java.io InputStream)
   (java.nio.charset StandardCharsets)))

(def ^:private max-bytes (* 1024 1024))

(defn- json-content? [request]
  (some-> (get-in request [:headers "content-type"])
          (str/split #";") first str/trim str/lower-case (= "application/json")))

(defn- parse
  "Devolve nil se o texto não for um objeto JSON. O aninhamento excessivo estoura a pilha."
  [text]
  (try
    (let [data (json/read-str text :key-fn #(keyword (str/replace % "_" "-")) :bigdec true)]
      (when (map? data) data))
    (catch Exception _ nil)
    (catch StackOverflowError _ nil)))

(defn wrap-json-body
  "Em POST, PUT e PATCH, lê o corpo JSON em `:json`, com chaves kebab-case. Uma rota com
  `:no-body? true` dispensa o corpo."
  [handler]
  (fn [{:keys [request-method ^InputStream body] :as request}]
    (if (or (not (#{:post :put :patch} request-method))
            (get-in request [:reitit.core/match :data :no-body?]))
      (handler request)
      (if-not (json-content? request)
        (error-response/build 415 "unsupported_media_type" "Envie o corpo como application/json.")
        (let [bytes (if body (.readNBytes body (inc max-bytes)) (byte-array 0))]
          (if (> (alength bytes) max-bytes)
            (error-response/build 413 "body_too_large" "O corpo passa de 1 MB.")
            (if-let [data (parse (String. bytes StandardCharsets/UTF_8))]
              (handler (assoc request :json data))
              (error-response/build 400 "invalid_json" "O corpo não é um objeto JSON válido."))))))))
