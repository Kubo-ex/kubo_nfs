(ns kubo-nfse.integrations.sefin.sefin-test
  (:require
   [clojure.data.json :as json]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [kubo-nfse.integrations.sefin.fetch-nfse :refer [fetch-nfse]]
   [kubo-nfse.integrations.sefin.find-access-key :refer [find-access-key]]
   [kubo-nfse.integrations.sefin.payload :as payload]
   [kubo-nfse.integrations.sefin.submit-dps :refer [submit-dps!]]
   [kubo-nfse.support.fake-sefin :refer [with-server]]
   [kubo-nfse.support.pfx :as pfx]))

(def ^:private dps-id "DPS3550308212ABC34501DE3500001000000000000042")
(def ^:private access-key (apply str (repeat 50 "1")))
(def ^:private dps-xml (.getBytes "<DPS>ação</DPS>" "UTF-8"))

(defn- input []
  {:environment "homologation"
   :certificate (pfx/open {:cnpj "12ABC34501DE35"})
   :dps-id      dps-id
   :dps-xml     dps-xml
   :access-key  access-key})

(defn- success [& {:as changes}]
  {:status 201
   :body   (json/write-str (merge {:tipoAmbiente 2 :idDps dps-id :chaveAcesso access-key
                                   :nfseXmlGZipB64 (payload/encode (.getBytes "<NFSe/>"))
                                   :alertas [{:codigo "A1" :descricao "Aviso"}]}
                                  changes))})

(defn- call [operation response]
  (with-server :after-request (constantly response) (fn [endpoints _] (operation endpoints (input)))))

(defn- submit-code [response]
  (get-in (call submit-dps! response) [:error :code]))

(deftest submit-with-client-certificate
  (doseq [mode [:after-request :handshake]]
    (testing mode
      (with-server mode (constantly (success))
        (fn [endpoints requests]
          (let [{:keys [ok]} (submit-dps! endpoints (input))
                [{:keys [method path body client]} & others] @requests]
            (is (= access-key (:access-key ok)))
            (is (= "<NFSe/>" (String. ^bytes (:nfse-xml ok))))
            (is (= [{:code "A1" :description "Aviso" :details nil}] (:alerts ok)))
            (is (= ["POST" "/SefinNacional/nfse"] [method path]))
            (is (= "CN=EMPRESA FICTICIA" (str client)) "certificado do contribuinte apresentado")
            (is (= "<DPS>ação</DPS>" (String. ^bytes (payload/decode (get (json/read-str body) "dpsXmlGZipB64")) "UTF-8")))
            (is (nil? others) "enviado uma única vez")))))))

(deftest submit-refused
  (is (= {:error {:code     :rejected
                  :messages [{:code "E0714" :description "Assinatura inválida" :details "x"}]}}
         (call submit-dps! {:status 400
                            :body   "{\"erros\":[{\"Codigo\":\"E0714\",\"Descricao\":\"Assinatura inválida\",\"Complemento\":\"x\"}]}"})))
  (is (= :certificate-refused (submit-code {:status 403 :body "<html>403</html>"}))))

(deftest submit-with-unknown-result
  (doseq [[case response] {"erro interno"        {:status 500 :body "{\"erros\":[{\"codigo\":\"E999\"}]}"}
                           "400 sem motivo"      {:status 400 :body "<html/>"}
                           "resposta cortada"    (assoc (success) :truncate? true)
                           "redirecionamento"    {:status 302 :body ""}
                           "nota de outra DPS"   (success :idDps "DPS1")
                           "outro ambiente"      (success :tipoAmbiente 1)
                           "chave malformada"    (success :chaveAcesso "1")
                           "XML ilegível"        (success :nfseXmlGZipB64 "abc")
                           "sem XML"             (success :nfseXmlGZipB64 nil)}]
    (is (= :unknown-result (submit-code response)) case)))

(deftest submit-timeout-and-connection-failures
  (testing "a Sefin recebeu, mas não respondeu a tempo"
    (with-server :after-request (constantly (assoc (success) :delay-ms 3000))
      (fn [endpoints requests]
        (is (= {:error {:code :unknown-result}} (submit-dps! (assoc endpoints :timeout-ms 1000) (input))))
        (is (= 1 (count @requests)) "não reenvia sozinho"))))
  (testing "servidor em que não confiamos: nada é enviado"
    (with-server :after-request (constantly (success))
      (fn [endpoints requests]
        (is (= {:error {:code :unknown-result}} (submit-dps! (dissoc endpoints :trust-managers) (input))))
        (is (= [] @requests)))))
  (testing "ambiente sem endereço"
    (is (thrown-with-msg? Exception #"Ambiente desconhecido"
                          (submit-dps! {:urls {} :timeout-ms 100} (input))))))

(deftest find-by-dps
  (is (= {:ok access-key}
         (call find-access-key {:status 200 :body (json/write-str {:idDps dps-id :chaveAcesso access-key})})))
  (is (= {:ok nil} (call find-access-key {:status 404 :body "{\"erro\":{\"codigo\":\"E1\"}}"})))
  (doseq [response [{:status 404 :body "<html>404</html>"} {:status 500 :body "{\"erro\":{}}"} {:status 403 :body ""}
                    {:status 200 :body (json/write-str {:idDps "DPS1" :chaveAcesso access-key})}]]
    (is (= {:error {:code :unavailable}} (call find-access-key response)) (pr-str response)))
  (with-server :after-request (constantly {:status 404 :body "{}"})
    (fn [endpoints requests]
      (find-access-key endpoints (input))
      (is (= [["GET" (str "/SefinNacional/dps/" dps-id)]] (map (juxt :method :path) @requests))))))

(deftest fetch-by-access-key
  (is (= "<NFSe/>" (String. ^bytes (:ok (call fetch-nfse (assoc (success) :status 200))))))
  (doseq [response [{:status 404 :body "{\"erro\":{}}"} (assoc (success :chaveAcesso "2") :status 200)]]
    (is (= {:error {:code :unavailable}} (call fetch-nfse response)))))

(deftest payload-limits
  (is (nil? (payload/decode nil)))
  (is (nil? (payload/decode "não é base64")))
  (is (nil? (payload/decode (payload/encode (byte-array (* 11 1024 1024))))) "bomba de compressão")
  (is (str/starts-with? (payload/encode dps-xml) "H4sI")))
