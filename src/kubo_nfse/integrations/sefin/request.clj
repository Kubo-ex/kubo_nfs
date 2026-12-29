(ns kubo-nfse.integrations.sefin.request
  (:require
   [clojure.data.json :as json]
   [clojure.string :as str]
   [clojure.tools.logging :as log]
   [kubo-nfse.platform.http.client-tls :as client-tls])
  (:import
   (java.io IOException)
   (java.net URI)
   (java.net.http HttpClient HttpClient$Redirect HttpClient$Version HttpRequest HttpRequest$BodyPublishers
                  HttpResponse HttpResponse$BodyHandlers)
   (java.nio.charset StandardCharsets)
   (java.time Duration)
   (java.util.concurrent ExecutionException TimeUnit TimeoutException)))

(defn- build-client ^HttpClient [certificate {:keys [trust-managers timeout-ms]}]
  (-> (HttpClient/newBuilder)
      (.sslContext (client-tls/ssl-context certificate trust-managers))
      (.version HttpClient$Version/HTTP_1_1)
      (.followRedirects HttpClient$Redirect/NEVER)
      (.connectTimeout (Duration/ofMillis (min 10000 timeout-ms)))
      .build))

(defn- build-request ^HttpRequest [url {:keys [method body]}]
  (-> (HttpRequest/newBuilder (URI/create url))
      (.header "Accept" "application/json")
      (.header "Content-Type" "application/json")
      (.method method (if body
                        (HttpRequest$BodyPublishers/ofString (json/write-str body))
                        (HttpRequest$BodyPublishers/noBody)))
      .build))

(defn- read-json
  "Mapa com as chaves em minúsculas, porque a Sefin varia entre `codigo` e `Codigo`; nil se o corpo
  não for um objeto JSON."
  [^bytes body]
  (try
    (let [value (json/read-str (String. body StandardCharsets/UTF_8) :key-fn (comp keyword str/lower-case))]
      (when (map? value) value))
    (catch Exception _ nil)))

(defn request!
  "Chama a Sefin do ambiente com o certificado do contribuinte. Devolve {:status :body}, ou nil se
  não houve resposta completa no prazo: nesse caso não dá para saber se ela processou o pedido.

  Um cliente por chamada, para que a conexão de um contribuinte nunca sirva a outro."
  [{:keys [urls timeout-ms] :as endpoints} {:keys [environment certificate path] :as request}]
  (let [url    (str (or (urls environment)
                        (throw (ex-info "Ambiente desconhecido" {:environment environment})))
                    path)
        client (build-client certificate endpoints)]
    (try
      (let [^HttpResponse response (-> (.sendAsync client (build-request url request) (HttpResponse$BodyHandlers/ofByteArray))
                                       (.get timeout-ms TimeUnit/MILLISECONDS))]
        {:status (.statusCode response)
         :body   (read-json (.body response))})
      (catch TimeoutException _
        (log/warn "Sefin não respondeu no prazo" environment)
        nil)
      (catch ExecutionException e
        (let [cause (ex-cause e)]
          (when-not (instance? IOException cause)
            (throw e))
          (log/warn "Falha na conexão com a Sefin" environment (str cause))
          nil))
      (finally
        (.shutdownNow client)))))
