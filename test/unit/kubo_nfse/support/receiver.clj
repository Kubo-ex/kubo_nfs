(ns kubo-nfse.support.receiver
  "Servidor local que recebe webhooks."
  (:require
   [kubo-nfse.platform.secret :as secret]
   [kubo-nfse.support.pfx :as pfx])
  (:import
   (com.sun.net.httpserver HttpExchange HttpHandler HttpServer HttpsConfigurator HttpsServer)
   (java.net InetSocketAddress)
   (java.security KeyStore)
   (java.security.cert Certificate)
   (java.util.concurrent Executors)
   (javax.net.ssl KeyManagerFactory SSLContext)))

(defn- tls-context []
  (let [{:keys [private-key chain]} (pfx/open {:server? true :name "localhost"})
        store   (doto (KeyStore/getInstance "PKCS12")
                  (.load nil nil)
                  (.setKeyEntry "servidor" (secret/reveal private-key) (char-array "x") (into-array Certificate chain)))
        factory (doto (KeyManagerFactory/getInstance "PKIX") (.init store (char-array "x")))]
    (doto (SSLContext/getInstance "TLS") (.init (.getKeyManagers factory) nil nil))))

(defn with-receiver
  "Chama `(f porta requisições)`. `respond`: função da requisição que devolve {:status :headers}."
  [{:keys [tls? respond] :or {respond (constantly {:status 204})}} f]
  (let [requests (atom [])
        address  (InetSocketAddress. "127.0.0.1" 0)
        server   ^HttpServer (if tls?
                               (doto (HttpsServer/create address 0) (.setHttpsConfigurator (HttpsConfigurator. (tls-context))))
                               (HttpServer/create address 0))
        executor (Executors/newVirtualThreadPerTaskExecutor)]
    (.createContext server "/"
                    (reify HttpHandler
                      (handle [_ exchange]
                        (with-open [exchange ^HttpExchange exchange]
                          (let [request {:method  (.getRequestMethod exchange)
                                         :uri     (str (.getRequestURI exchange))
                                         :headers (update-vals (into {} (.getRequestHeaders exchange)) first)
                                         :body    (slurp (.getRequestBody exchange))}
                                {:keys [status headers]} (do (swap! requests conj request) (respond request))]
                            (doseq [[k v] headers] (.set (.getResponseHeaders exchange) k v))
                            (.sendResponseHeaders exchange status -1))))))
    (.setExecutor server executor)
    (.start server)
    (try
      (f (.getPort (.getAddress server)) requests)
      (finally (.stop server 0) (.shutdownNow executor)))))
