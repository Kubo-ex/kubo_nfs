(ns kubo-nfse.support.fake-r2
  "Servidor local com as regras do R2 que usamos: grava só se o objeto não existe e recusa corpo
  diferente do hash assinado. A assinatura em si é testada com os exemplos da AWS."
  (:require
   [kubo-nfse.integrations.archive.object-store :as object-store]
   [kubo-nfse.platform.crypto.sha256 :as sha256]
   [kubo-nfse.platform.secret :as secret])
  (:import
   (com.sun.net.httpserver HttpExchange HttpHandler HttpServer)
   (java.net InetSocketAddress)
   (java.util.concurrent Executors)))

(defn- respond [objects {:keys [method path headers body]}]
  (let [existing (get @objects path)]
    (cond
      (not (re-find #"^AWS4-HMAC-SHA256 Credential=teste/\d{8}/auto/s3/aws4_request,SignedHeaders=.*host.*,Signature=[0-9a-f]{64}$"
                    (get headers "Authorization" "")))         {:status 403}
      (not= (sha256/hex body) (get headers "X-amz-content-sha256")) {:status 400}
      (= "GET" method)                                              (if existing {:status 200 :body existing} {:status 404})
      (not= ["PUT" "*"] [method (get headers "If-none-match")])     {:status 405}
      existing                                                      {:status 412}
      :else                                                         (do (swap! objects assoc path body) {:status 200}))))

(defn config [port]
  {:endpoint          (str "http://127.0.0.1:" port)
   :access-key-id     "teste"
   :secret-access-key (secret/secret "segredo")
   :buckets           {"homologation" "teste-homologation" "production" "teste-production"}})

(defn with-r2
  "Chama `(f {:store :config :objects :requests :override})`. `override`: atom com uma função
  (requisição, resposta normal) → resposta."
  [f]
  (let [objects  (atom {})
        requests (atom [])
        override (atom (fn [_ respond!] (respond!)))
        server   (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
        executor (Executors/newVirtualThreadPerTaskExecutor)]
    (.createContext server "/"
                    (reify HttpHandler
                      (handle [_ exchange]
                        (with-open [exchange ^HttpExchange exchange]
                          (let [request {:method  (.getRequestMethod exchange)
                                         :path    (str (.getRequestURI exchange))
                                         :headers (update-vals (into {} (.getRequestHeaders exchange)) first)
                                         :body    (.readAllBytes (.getRequestBody exchange))}
                                {:keys [status ^bytes body]} (do (swap! requests conj request)
                                                                 (@override request #(respond objects request)))]
                            (.sendResponseHeaders exchange status (if body (alength body) -1))
                            (when body (.write (.getResponseBody exchange) body)))))))
    (.setExecutor server executor)
    (.start server)
    (try
      (let [config (config (.getPort (.getAddress server)))]
        (f {:config config :store (assoc (object-store/create config) :timeout-ms 1000)
            :objects objects :requests requests :override override}))
      (finally (.stop server 0) (.shutdownNow executor)))))
