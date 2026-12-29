(ns kubo-nfse.integrations.webhook.send
  "Entrega HTTP a um endereço escolhido pelo cliente. Conecta exatamente no IP conferido: o
  HttpClient do JDK resolveria o nome de novo, e o DNS poderia apontar para a rede interna entre a
  conferência e a conexão. Só a linha de status interessa, então o HTTP cabe aqui."
  (:require
   [clojure.string :as str]
   [kubo-nfse.integrations.webhook.public-address :refer [public?]])
  (:import
   (java.io IOException InputStream)
   (java.net InetAddress InetSocketAddress Socket SocketTimeoutException URI UnknownHostException)
   (java.nio.charset StandardCharsets)
   (javax.net.ssl SSLException SSLSocket SSLSocketFactory)))

(def ^:private default-timeout-ms 10000)
(def ^:private max-status-line 1000)

(defn- error [code]
  {:error {:code code}})

(defn- port [^URI uri]
  (cond (pos? (.getPort uri)) (.getPort uri)
        (= "https" (.getScheme uri)) 443
        :else 80))

(defn- start-tls ^Socket [^Socket socket ^URI uri ^SSLSocketFactory factory]
  (let [host (str/replace (.getHost uri) #"^\[|\]$" "")
        tls  ^SSLSocket (.createSocket factory socket host (int (port uri)) true)]
    (.setSSLParameters tls (doto (.getSSLParameters tls)
                             (.setEndpointIdentificationAlgorithm "HTTPS")))
    (.startHandshake tls)
    tls))

(defn- request-bytes ^bytes [^URI uri headers ^String body]
  (let [content (.getBytes body StandardCharsets/UTF_8)
        path    (str (or (not-empty (.getRawPath uri)) "/") (some->> (.getRawQuery uri) (str "?")))
        head    (concat [(str "POST " path " HTTP/1.1")
                         (str "Host: " (.getHost uri) (when (pos? (.getPort uri)) (str ":" (.getPort uri))))
                         "Content-Type: application/json; charset=utf-8"
                         (str "Content-Length: " (alength content))
                         "User-Agent: kubo_nfse"
                         "Connection: close"]
                        (map (fn [[k v]] (str k ": " v)) headers))]
    (byte-array (concat (.getBytes (str (str/join "\r\n" head) "\r\n\r\n") StandardCharsets/US_ASCII)
                        content))))

(defn- read-status
  "Código da linha `HTTP/1.1 200 …`, ou nil se não for HTTP."
  [^InputStream in]
  (loop [line (StringBuilder.)]
    (let [b (.read in)]
      (if (or (neg? b) (= b (int \newline)) (>= (.length line) max-status-line))
        (some-> (re-find #"^HTTP/1\.[01] ([0-9]{3})\b" (str line)) second parse-long)
        (recur (.append line (char b)))))))

(defn- exchange! [^Socket socket ^URI uri {:keys [headers body]} tls-factory]
  (let [connection (if (= "https" (.getScheme uri)) (start-tls socket uri tls-factory) socket)]
    (doto (.getOutputStream connection)
      (.write (request-bytes uri headers body))
      (.flush))
    (read-status (.getInputStream connection))))

(defn- close-after!
  "Fecha o socket no prazo, em qualquer fase: o tempo limite do próprio socket recomeça a cada byte."
  ^Thread [^Socket socket timeout-ms expired?]
  (Thread/startVirtualThread
   (fn []
     (try
       (Thread/sleep (long timeout-ms))
       (vreset! expired? true)
       (.close socket)
       (catch InterruptedException _ nil)))))

(defn- post! [^InetAddress address ^URI uri request {:keys [timeout-ms tls-factory]}]
  (let [expired? (volatile! false)]
    (with-open [socket (Socket.)]
      (let [watchdog (close-after! socket timeout-ms expired?)]
        (try
          (.connect socket (InetSocketAddress. address (int (port uri))) (int timeout-ms))
          (let [status (exchange! socket uri request tls-factory)]
            (cond
              @expired?                       (error :timeout)
              (nil? status)                   (error :invalid-response)
              (<= 200 status 299)             {:ok {:status status}}
              :else                           (error (keyword (str "http-" status)))))
          (catch IOException e
            (error (cond
                     (or @expired? (instance? SocketTimeoutException e)) :timeout
                     (instance? SSLException e)                          :tls-failed
                     :else                                               :connection-failed)))
          (finally (.interrupt watchdog)))))))

(defn send!
  "POST de `{:url :headers :body}`. Devolve {:ok {:status …}} para 2xx, ou {:error {:code …}}. Não
  segue redirecionamento. `private-network-allowed?` libera endereços internos."
  [{:keys [private-network-allowed? timeout-ms tls-factory]
    :or   {timeout-ms default-timeout-ms tls-factory (SSLSocketFactory/getDefault)}}
   {:keys [url] :as request}]
  (let [uri (URI. (.toASCIIString (URI. url)))]
    (try
      (let [addresses (InetAddress/getAllByName (.getHost uri))]
        (if (or private-network-allowed? (every? public? addresses))
          (post! (first addresses) uri request {:timeout-ms timeout-ms :tls-factory tls-factory})
          (error :address-not-allowed)))
      (catch UnknownHostException _
        (error :unknown-host)))))
