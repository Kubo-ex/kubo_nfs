(ns kubo-nfse.support.fake-sefin
  "Servidor HTTPS local que imita a Sefin. No modo :after-request, pede o certificado do cliente só
  depois de ler a requisição, por renegociação TLS 1.2, como faz o IIS da Sefin."
  (:require
   [clojure.string :as str]
   [kubo-nfse.platform.secret :as secret]
   [kubo-nfse.support.pfx :as pfx])
  (:import
   (java.io InputStream)
   (java.net InetAddress SocketException SocketTimeoutException)
   (java.security KeyStore)
   (java.security.cert Certificate X509Certificate)
   (javax.net.ssl HandshakeCompletedListener KeyManagerFactory SSLContext SSLServerSocket SSLSocket TrustManager TrustManagerFactory
                  X509TrustManager)))

(def ^:private accept-any-client
  (reify X509TrustManager
    (checkClientTrusted [_ _ _])
    (checkServerTrusted [_ _ _])
    (getAcceptedIssuers [_] (make-array X509Certificate 0))))

(defn- empty-store ^KeyStore []
  (doto (KeyStore/getInstance "PKCS12") (.load nil nil)))

(defn- server-context ^SSLContext []
  (let [{:keys [private-key chain]} (pfx/open {:server? true :name "localhost"})
        store   (doto (empty-store)
                  (.setKeyEntry "servidor" (secret/reveal private-key) (char-array "x") (into-array Certificate chain)))
        factory (doto (KeyManagerFactory/getInstance "PKIX") (.init store (char-array "x")))]
    (doto (SSLContext/getInstance "TLS")
      (.init (.getKeyManagers factory) (into-array TrustManager [accept-any-client]) nil))))

(defn trust-managers
  "Confiança só no servidor falso."
  []
  (let [store (doto (empty-store)
                (.setCertificateEntry "servidor" (first (:chain (pfx/open {:server? true :name "localhost"})))))]
    (vec (.getTrustManagers (doto (TrustManagerFactory/getInstance "PKIX") (.init store))))))

(defn- read-line! [^InputStream in]
  (loop [line (StringBuilder.)]
    (let [b (.read in)]
      (cond
        (neg? b)       nil
        (= b (int \newline)) (str/trim (str line))
        :else          (recur (.append line (char b)))))))

(defn- read-request [^InputStream in]
  (when-let [line (read-line! in)]
    (let [[method path] (str/split line #" ")
          headers (into {} (map #(let [[k v] (str/split % #":\s*" 2)] [(str/lower-case k) v]))
                        (take-while seq (repeatedly #(read-line! in))))
          length  (parse-long (get headers "content-length" "0"))]
      {:method method :path path :headers headers
       :body   (String. (.readNBytes in (int length)) "UTF-8")})))

(defn- renegotiate!
  "Pede o certificado na conexão já aberta. O JDK só avança a negociação enquanto alguém lê."
  [^SSLSocket socket]
  (let [done (promise)]
    (.addHandshakeCompletedListener socket (reify HandshakeCompletedListener
                                             (handshakeCompleted [_ _] (deliver done true))))
    (.setNeedClientAuth socket true)
    (.startHandshake socket)
    (.setSoTimeout socket 20)
    (loop [attempts 100]
      (when-not (or (realized? done) (zero? attempts))
        (try (.read (.getInputStream socket)) (catch SocketTimeoutException _ nil))
        (recur (dec attempts))))
    (.setSoTimeout socket 0)))

(defn- answer! [^SSLSocket socket mode handler requests]
  (when-let [request (read-request (.getInputStream socket))]
    (when (= :after-request mode)
      (renegotiate! socket))
    (let [request (assoc request :client (.getSubjectX500Principal
                                          ^X509Certificate (first (.getPeerCertificates (.getSession socket)))))
          _       (swap! requests conj request)
          {:keys [status ^String body delay-ms truncate?]} (handler request)
          bytes   (.getBytes (or body "") "UTF-8")
          out     (.getOutputStream socket)]
      (when delay-ms (Thread/sleep (long delay-ms)))
      (.write out (.getBytes (str "HTTP/1.1 " status " X\r\nContent-Type: application/json\r\nConnection: close\r\n"
                                  "Content-Length: " (+ (alength bytes) (if truncate? 10 0)) "\r\n\r\n")))
      (.write out bytes)
      (.flush out))))

(defn with-server
  "Chama `(f endpoints requests)` com o servidor no ar. `handler`: requisição → {:status :body}, com
  :delay-ms ou :truncate? para simular falhas."
  [mode handler f]
  (let [requests (atom [])
        server   ^SSLServerSocket (.createServerSocket (.getServerSocketFactory (server-context)) 0 50
                                                       (InetAddress/getLoopbackAddress))
        url      (str "https://localhost:" (.getLocalPort server) "/SefinNacional")]
    (case mode
      :after-request (.setEnabledProtocols server (into-array String ["TLSv1.2"]))
      :handshake     (.setNeedClientAuth server true))
    (.start (Thread/ofVirtual)
            #(try
               (while true
                 (let [socket (.accept server)]
                   (.start (Thread/ofVirtual)
                           (fn [] (try (with-open [s socket] (answer! s mode handler requests))
                                       (catch Exception _ nil))))))
               (catch SocketException _ nil)))
    (try
      (f {:urls {"homologation" url} :timeout-ms 5000 :trust-managers (trust-managers)} requests)
      (finally (.close server)))))
