(ns kubo-nfse.integrations.webhook.send-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [kubo-nfse.integrations.webhook.public-address :refer [public?]]
   [kubo-nfse.integrations.webhook.send :refer [send!]]
   [kubo-nfse.support.fake-sefin :as fake-sefin]
   [kubo-nfse.support.receiver :refer [with-receiver]])
  (:import
   (java.net InetAddress ServerSocket)
   (javax.net.ssl SSLContext TrustManager)))

(defn- trusting-factory []
  (.getSocketFactory (doto (SSLContext/getInstance "TLS")
                       (.init nil (into-array TrustManager (fake-sefin/trust-managers)) nil))))

(defn- post! [url & {:as options}]
  (send! (merge {:private-network-allowed? true :timeout-ms 3000} options)
         {:url url :headers {"Kubo-Event-Id" "e1"} :body "{\"a\":\"ção\"}"}))

(deftest public-addresses
  (doseq [address ["8.8.8.8" "100.63.255.255" "100.128.0.1" "172.15.0.1" "172.32.0.1" "2606:4700::1111" "2800:3f0::1"]]
    (is (public? (InetAddress/getByName address)) address))
  (doseq [address ["127.0.0.1" "127.9.9.9" "0.0.0.0" "0.1.2.3" "10.0.0.1" "172.16.0.1" "172.31.255.255" "192.168.1.1"
                   "169.254.169.254" "100.64.0.1" "100.127.255.255" "192.0.0.1" "198.18.0.1" "198.19.255.255" "224.0.0.1" "240.0.0.1"
                   "255.255.255.255" "::1" "::" "fe80::1" "fc00::1" "fd12::1" "ff02::1" "::ffff:127.0.0.1" "::ffff:10.0.0.1"
                   "64:ff9b::7f00:1" "2002:7f00:1::" "2001::1" "2001:db8::1"]]
    (is (not (public? (InetAddress/getByName address))) address)))

(deftest internal-addresses-are-never-contacted
  (with-receiver {}
    (fn [port requests]
      (doseq [host ["127.0.0.1" "localhost" "[::1]" "[::ffff:127.0.0.1]" "2130706433" "0x7f.1" "127.1"]]
        (let [{:keys [error]} (post! (str "http://" host ":" port "/") :private-network-allowed? false)]
          (is (#{:address-not-allowed :unknown-host} (:code error)) host)))
      (is (= {:error {:code :address-not-allowed}}
             (post! "http://169.254.169.254/latest/meta-data" :private-network-allowed? nil)))
      (is (= [] @requests)))))

(deftest delivery-over-tls
  (with-receiver {:tls? true}
    (fn [port requests]
      (is (= {:ok {:status 204}} (post! (str "https://localhost:" port "/a/b?x=1&y=%20") :tls-factory (trusting-factory))))
      (let [[{:keys [method uri headers body]}] @requests]
        (is (= ["POST" "/a/b?x=1&y=%20" "{\"a\":\"ção\"}"] [method uri body]))
        (is (= ["e1" (str "localhost:" port) "application/json; charset=utf-8"]
               (map headers ["Kubo-event-id" "Host" "Content-type"]))))
      (testing "certificado que não vale"
        (is (= {:error {:code :tls-failed}} (post! (str "https://localhost:" port "/"))) "autoridade desconhecida")
        (is (= {:error {:code :tls-failed}}
               (post! (str "https://127.0.0.1:" port "/") :tls-factory (trusting-factory))) "outro nome")
        (is (= 1 (count @requests)))))))

(deftest refused-deliveries
  (doseq [[status code] {301 :http-301 400 :http-400 500 :http-500}]
    (with-receiver {:respond (constantly {:status status :headers {"Location" "/outro"}})}
      (fn [port requests]
        (is (= {:error {:code code}} (post! (str "http://127.0.0.1:" port))))
        (is (= 1 (count @requests)) "não segue redirecionamento"))))
  (is (= {:error {:code :connection-failed}} (post! "http://127.0.0.1:1/")))
  (is (= {:error {:code :unknown-host}} (post! "http://nao-existe.invalid/"))))

(defn- with-raw-server
  "Servidor que escreve `chunks` devagar, sem ler o pedido."
  [chunks f]
  (with-open [server (ServerSocket. 0 5 (InetAddress/getByName "127.0.0.1"))]
    (let [writer (future (try (with-open [socket (.accept server)]
                                (doseq [chunk chunks]
                                  (.write (.getOutputStream socket) (.getBytes ^String chunk))
                                  (.flush (.getOutputStream socket))
                                  (Thread/sleep 100)))
                              (catch Exception _ nil)))]
      (try (f (.getLocalPort server)) (finally (future-cancel writer))))))

(deftest misbehaving-servers
  (testing "um byte de cada vez não estica o prazo"
    (with-raw-server (repeat 100 "H")
      (fn [port]
        (let [start (System/nanoTime)]
          (is (= {:error {:code :timeout}} (post! (str "http://127.0.0.1:" port "/") :timeout-ms 500)))
          (is (< (/ (- (System/nanoTime) start) 1e6) 2000))))))
  (testing "resposta que não é HTTP"
    (with-raw-server ["SSH-2.0-OpenSSH\r\n"]
      (fn [port] (is (= {:error {:code :invalid-response}} (post! (str "http://127.0.0.1:" port "/"))))))))
