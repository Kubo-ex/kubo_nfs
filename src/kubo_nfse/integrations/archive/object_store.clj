(ns kubo-nfse.integrations.archive.object-store
  "Acesso ao Cloudflare R2 pela API do S3. Só grava e lê: não há como apagar por aqui (ADR-0010)."
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.integrations.archive.sign-request :refer [sign-request]])
  (:import
   (java.io IOException)
   (java.net URI)
   (java.net.http HttpClient HttpClient$Redirect HttpClient$Version HttpRequest HttpRequest$BodyPublishers
                  HttpResponse HttpResponse$BodyHandlers)
   (java.time Duration Instant)
   (java.util.concurrent ExecutionException TimeUnit TimeoutException)))

(def ^:private variables
  {[:endpoint]               "R2_ENDPOINT"
   [:access-key-id]          "R2_ACCESS_KEY_ID"
   [:secret-access-key]      "R2_SECRET_ACCESS_KEY"
   [:buckets "homologation"] "R2_BUCKET_HOMOLOGATION"
   [:buckets "production"]   "R2_BUCKET_PRODUCTION"})

(defn create
  "Devolve nil se nada estiver configurado: os XMLs ficam no banco. Configuração pela metade é erro."
  [config]
  (let [missing (sort (keep (fn [[path variable]] (when (nil? (get-in config path)) variable)) variables))]
    (cond
      (= (count missing) (count variables)) nil
      (seq missing) (throw (ex-info (str "Configuração do R2 incompleta. Falta: " (apply str (interpose ", " missing))) {}))
      :else         (merge {:region     "auto"
                            :timeout-ms 20000
                            :client     (-> (HttpClient/newBuilder)
                                            (.version HttpClient$Version/HTTP_1_1)
                                            (.followRedirects HttpClient$Redirect/NEVER)
                                            (.connectTimeout (Duration/ofSeconds 5))
                                            .build)}
                           config))))

(defn- build-request ^HttpRequest [store ^URI uri {:keys [method headers ^bytes body]}]
  (let [builder (HttpRequest/newBuilder uri)]
    (doseq [[k v] (sign-request store {:method method :uri uri :headers headers :body body :instant (Instant/now)})]
      (.header builder k v))
    (.build (.method builder method (if body
                                      (HttpRequest$BodyPublishers/ofByteArray body)
                                      (HttpRequest$BodyPublishers/noBody))))))

(defn request!
  "{:status :body} da resposta, ou nil se ela não veio completa no prazo.
  `request`: {:method :environment :key :headers :body}."
  [{:keys [endpoint buckets ^HttpClient client timeout-ms] :as store} {:keys [method environment key] :as request}]
  (let [uri    (URI/create (str endpoint "/" (get buckets environment) "/" key))
        future (.sendAsync client (build-request store uri request) (HttpResponse$BodyHandlers/ofByteArray))]
    (try
      (let [^HttpResponse response (.get future timeout-ms TimeUnit/MILLISECONDS)]
        {:status (.statusCode response) :body (.body response)})
      (catch TimeoutException _
        (.cancel future true)
        (log/warn "O R2 não respondeu no prazo:" method)
        nil)
      (catch ExecutionException e
        (when-not (instance? IOException (ex-cause e))
          (throw e))
        (log/warn "Falha na conexão com o R2:" method (str (ex-cause e)))
        nil))))
