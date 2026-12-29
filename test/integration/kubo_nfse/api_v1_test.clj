(ns kubo-nfse.api-v1-test
  "Contrato HTTP, com o processo `api` de verdade."
  (:require
   [clojure.data.json :as json]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing use-fixtures]]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.secret :as secret]
   [kubo-nfse.support.custody :as custody]
   [kubo-nfse.support.database :as database :refer [*ds*]]
   [kubo-nfse.support.issuer :as issuer]
   [kubo-nfse.support.openapi :as openapi]
   [kubo-nfse.support.pfx :as pfx]
   [kubo-nfse.support.receiver :refer [with-receiver]]
   [kubo-nfse.support.wait :as wait]
   [kubo-nfse.system :as system])
  (:import
   (java.net URI)
   (java.net.http HttpClient HttpRequest HttpRequest$BodyPublishers HttpResponse HttpResponse$BodyHandlers)
   (org.eclipse.jetty.server Server ServerConnector)))

(def ^:dynamic *base-url* nil)

(def ^:private admin-key "kubo_nfse_chave-de-administrador-dos-testes")

(defn- with-api [f]
  (let [system (system/start! :api {:webhooks     {:private-network-allowed? true}
                                    :admin        {:api-key (secret/secret admin-key)}
                                    :certificates (custody/api-config)
                                    :archive (custody/archive-config) :db           database/*config*
                                    :http         {:host "127.0.0.1" :port 0}})
        port   (.getLocalPort ^ServerConnector (first (.getConnectors ^Server (::system/http system))))]
    (try
      (binding [*base-url* (str "http://127.0.0.1:" port)] (f))
      (finally (system/stop! system)))))

(use-fixtures :each database/with-migrated-database with-api)

(defn- request [method path api-key body]
  (let [builder  (cond-> (HttpRequest/newBuilder (URI. (str *base-url* path)))
                   api-key (.header "Authorization" (str "Bearer " api-key))
                   body    (.header "Content-Type" "application/json"))
        response ^HttpResponse
        (.send (HttpClient/newHttpClient)
               (.build (.method builder method
                                (if body
                                  (HttpRequest$BodyPublishers/ofString (json/write-str body))
                                  (HttpRequest$BodyPublishers/noBody))))
               (HttpResponse$BodyHandlers/ofString))]
    (is (empty? (openapi/response-problems method path (.statusCode response) (json/read-str (.body response))))
        "a resposta segue a documentação")
    {:status  (.statusCode response)
     :headers (into {} (.map (.headers response)))
     :body    (json/read-str (.body response) :key-fn keyword)}))

(defn- create-client! []
  (let [{:keys [id api_key]} (:body (request "POST" "/v1/clients" admin-key {:name "Teste"}))]
    {:id id :api-key api_key}))

(def ^:private taxpayer
  {:document          "12.ABC.345/01DE-35"
   :legal_name        "Empresa Fictícia Ltda"
   :municipality_code "3550308"
   :simples_nacional  "me_epp"})

(defn- code [response]
  (get-in response [:body :error :code]))

(deftest authentication
  (let [{:keys [id api-key]} (create-client!)
        status #(:status (request "GET" (str "/v1/taxpayers/" (random-uuid)) % nil))]
    (is (= 401 (status nil)))
    (is (= 401 (status "kubo_nfse_errada")))
    (is (= 404 (status api-key)) "autenticado")
    (is (= 401 (:status (request "POST" "/v1/taxpayers" nil taxpayer))))
    (testing "a chave não é guardada em claro"
      (is (not (str/includes? (pr-str (map #(update % :api-key-hash (fn [b] (String. ^bytes b "ISO-8859-1")))
                                           (query/run! *ds* {:select [:*] :from :api-clients})))
                              api-key))))
    (testing "troca de chave"
      (let [rotate  #(request "POST" (str "/v1/clients/" id "/rotate-key") admin-key nil)
            new-key (get-in (rotate) [:body :api_key])]
        (is (= [401 404] [(status api-key) (status new-key)]))
        (testing "cliente bloqueado"
          (is (= 200 (:status (request "DELETE" (str "/v1/clients/" id) admin-key nil))))
          (is (= 401 (status new-key)))
          (is (= [404 "api_client_not_found"] ((juxt :status code) (rotate)))))))))

(deftest manage-clients
  (let [created (request "POST" "/v1/clients" admin-key {:name "Kubo"})
        listed  (request "GET" "/v1/clients" admin-key nil)]
    (is (= [201 ["no-store"]] [(:status created) (get-in created [:headers "cache-control"])]))
    (is (= [["Kubo" nil]] (map (juxt :name :disabled_at) (get-in listed [:body :clients]))))
    (is (not (str/includes? (pr-str (:body listed)) (get-in created [:body :api_key]))))
    (is (= [422 422 422] (map #(:status (request "POST" "/v1/clients" admin-key %)) [{} {:name " "} {:name "x" :extra 1}])))
    (is (= [404 404] (map #(:status (request "DELETE" (str "/v1/clients/" %) admin-key nil)) [(random-uuid) "invalido"])))
    (testing "uma chave não abre as rotas da outra"
      (doseq [key [nil "errada" (get-in created [:body :api_key])]]
        (is (= [401 401 401 401]
               (map :status [(request "GET" "/v1/clients" key nil)
                             (request "POST" "/v1/clients" key {:name "Invasor"})
                             (request "POST" (str "/v1/clients/" (get-in created [:body :id]) "/rotate-key") key nil)
                             (request "DELETE" (str "/v1/clients/" (get-in created [:body :id])) key nil)]))))
      (is (= 401 (:status (request "POST" "/v1/taxpayers" admin-key taxpayer))))
      (is (= 1 (count (query/run! *ds* {:select [:*] :from :api-clients})))))))

(deftest municipalities
  (let [{:keys [api-key]} (create-client!)
        path   "/v1/municipalities/3550308"
        body   {:name "São Paulo" :national_issuer true}
        listed #(request "GET" (str "/v1/municipalities" %1) %2 nil)]
    (is (= [200 {:municipalities []}] ((juxt :status :body) (listed "" api-key))))
    (is (= [200 "SP"] ((juxt :status (comp :state :body)) (request "PUT" path admin-key body))))
    (is (= [["3550308" "São Paulo" true]]
           (map (juxt :code :name :national_issuer)
                (get-in (listed "?state=SP&national_issuer=true" api-key) [:body :municipalities]))))
    (is (= [422 422 422] (map :status [(request "PUT" "/v1/municipalities/123" admin-key body)
                                       (request "PUT" path admin-key {})
                                       (listed "?state=sp" api-key)])))
    (testing "o cliente só consulta; o administrador só preenche"
      (is (= [401 401 401] (map :status [(request "PUT" path api-key body) (request "DELETE" path api-key nil)
                                         (listed "" admin-key)]))))
    (is (= [200 404] (map :status (repeatedly 2 #(request "DELETE" path admin-key nil)))))))

(deftest webhook-and-events
  (with-receiver {}
    (fn [port requests]
      (let [{:keys [api-key]} (create-client!)
            other   (:api-key (create-client!))
            url     (str "http://127.0.0.1:" port "/w")
            put     #(request "PUT" "/v1/webhook" api-key {:url %})
            shown   #(request "GET" "/v1/webhook" api-key nil)
            worker  (system/start! :worker {:certificates (custody/worker-config)
                                            :archive (custody/archive-config) :db           database/*config*
                                            :webhooks     {:private-network-allowed? true}
                                            :worker       {:id "teste" :heartbeat-interval-ms 1000 :concurrency 2
                                                           :poll-interval-ms 50 :lock-timeout-ms 60000}})]
        (try
          (is (= [404 404 404 404] (map :status [(shown) (request "DELETE" "/v1/webhook" api-key nil)
                                                 (request "POST" "/v1/webhook/test" api-key nil)
                                                 (request "POST" "/v1/webhook/rotate-secret" api-key nil)])))
          (is (= [422 422] (map (comp :status put) ["ftp://x" nil])))
          (let [created (put url)]
            (is (= [201 ["no-store"]] [(:status created) (get-in created [:headers "cache-control"])]))
            (is (str/starts-with? (get-in created [:body :secret]) "whsec_"))
            (is (= [200 {:url url}] ((juxt :status :body) (put url))))
            (is (not (str/includes? (pr-str (shown)) (get-in created [:body :secret])))))
          (let [{:keys [status body]} (request "POST" "/v1/webhook/test" api-key nil)]
            (is (= 202 status))
            (is (wait/until #(some? (get-in (shown) [:body :last_delivered_at]))) "entregue pelo worker")
            (is (= [(:id body)] (map #(get-in % [:headers "Kubo-event-id"]) @requests)))
            (let [events (request "GET" "/v1/events?limit=10" api-key nil)]
              (is (= [[(:id body) "webhook.test"]] (map (juxt :id :type) (get-in events [:body :events]))))
              (is (= [] (get-in (request "GET" (str "/v1/events?after=" (get-in events [:body :next_cursor])) api-key nil)
                                [:body :events])))))
          (is (= [] (get-in (request "GET" "/v1/events" other nil) [:body :events])))
          (is (= 422 (:status (request "GET" "/v1/events?limit=0" api-key nil))))
          (is (= 200 (:status (request "POST" "/v1/webhook/rotate-secret" api-key nil))))
          (is (= [404 200 404] (map :status [(request "GET" "/v1/webhook" other nil)
                                             (request "DELETE" "/v1/webhook" api-key nil) (shown)])))
          (finally (system/stop! worker)))))))

(deftest documentation
  (let [fetch (fn [path]
                (let [response ^HttpResponse (.send (HttpClient/newHttpClient)
                                                    (.build (HttpRequest/newBuilder (URI. (str *base-url* path))))
                                                    (HttpResponse$BodyHandlers/ofString))]
                  [(.statusCode response) (.orElse (.firstValue (.headers response) "content-type") nil)
                   (.orElse (.firstValue (.headers response) "content-security-policy") "") (.body response)]))]
    (is (= [200 "text/html;charset=utf-8"] (take 2 (fetch "/docs"))))
    (is (= [200 "text/javascript; charset=utf-8"] (take 2 (fetch "/docs/scalar-1.89.0.js"))))
    (is (str/includes? (nth (fetch "/docs") 2) "connect-src 'self'"))
    (is (= "3.1.0" (get (json/read-str (last (fetch "/openapi.json"))) "openapi")))))

(deftest register-and-read-taxpayer
  (let [{:keys [api-key]} (create-client!)
        created (request "POST" "/v1/taxpayers" api-key taxpayer)
        shown   (request "GET" (str "/v1/taxpayers/" (get-in created [:body :id])) api-key nil)]
    (is (= 201 (:status created)))
    (is (= 200 (:status shown)))
    (is (= {:id                     (get-in created [:body :id])
            :document               "12ABC34501DE35"
            :document_type          "cnpj"
            :legal_name             "Empresa Fictícia Ltda"
            :municipality_code      "3550308"
            :municipal_registration nil
            :simples_nacional       "me_epp"
            :special_tax_regime     "none"}
           (dissoc (:body shown) :created_at)))
    (is (re-matches #"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d.*Z" (get-in shown [:body :created_at])))
    (testing "o mesmo documento, com outra pontuação, não se repete"
      (let [again (request "POST" "/v1/taxpayers" api-key (assoc taxpayer :document "12abc34501de35"))]
        (is (= [409 "taxpayer_already_exists"] [(:status again) (code again)]))))))

(deftest invalid-taxpayers
  (let [{:keys [api-key]} (create-client!)
        details (fn [body]
                  (let [response (request "POST" "/v1/taxpayers" api-key body)]
                    (is (= [422 "invalid_input"] [(:status response) (code response)]))
                    (get-in response [:body :error :details])))]
    (is (= #{:document :legal_name :municipality_code :simples_nacional}
           (set (keys (details {})))))
    (is (= {:document ["CPF ou CNPJ inválido"]} (details (assoc taxpayer :document "11222333000182"))))
    (is (= {:document ["CPF ou CNPJ inválido"]} (details (assoc taxpayer :document ""))))
    (is (= {:document ["CPF ou CNPJ inválido"]} (details (assoc taxpayer :document 123))))
    (is (= {:apelido ["campo desconhecido"]} (details (assoc taxpayer :apelido "x"))))
    (is (= {:legal_name ["texto de 1 a 300 caracteres, sem caracteres de controle"]} (details (assoc taxpayer :legal_name "  "))))
    (is (= [:simples_nacional] (keys (details (assoc taxpayer :simples_nacional "sim")))))))

(deftest update-taxpayer
  (let [{:keys [api-key]} (create-client!)
        id    (get-in (request "POST" "/v1/taxpayers" api-key
                               (assoc taxpayer :municipal_registration "123")) [:body :id])
        path  (str "/v1/taxpayers/" id)
        shown #(:body (request "GET" path api-key nil))
        before (shown)]
    (is (= [200 {:id id}]
           ((juxt :status :body) (request "PATCH" path api-key {:simples_nacional "not_opted" :municipal_registration nil}))))
    (is (= (assoc before :simples_nacional "not_opted" :municipal_registration nil) (shown))
        "o que não foi informado não muda")
    (testing "alterações recusadas"
      (is (= [422 422 422 422]
             (map #(:status (request "PATCH" path api-key %))
                  [{} {:document "11222333000181"} {:environment "production"} {:legal_name nil}])))
      (is (= 404 (:status (request "PATCH" (str "/v1/taxpayers/" (random-uuid)) api-key {:legal_name "X"})))))))

(deftest clients-are-isolated
  (let [a  (:api-key (create-client!))
        b  (:api-key (create-client!))
        id (get-in (request "POST" "/v1/taxpayers" a taxpayer) [:body :id])]
    (is (= "taxpayer_not_found" (code (request "GET" (str "/v1/taxpayers/" id) b nil))))
    (is (= "taxpayer_not_found" (code (request "PATCH" (str "/v1/taxpayers/" id) b {:legal_name "Invasor"}))))
    (is (= "Empresa Fictícia Ltda" (get-in (request "GET" (str "/v1/taxpayers/" id) a nil) [:body :legal_name])))
    (is (= 201 (:status (request "POST" "/v1/taxpayers" b taxpayer))) "o mesmo documento vale para outro cliente")
    (is (= 404 (:status (request "GET" "/v1/taxpayers/nao-e-uuid" a nil))))))

(deftest certificates
  (let [{:keys [api-key]} (create-client!)
        other       (:api-key (create-client!))
        taxpayer-id (get-in (request "POST" "/v1/taxpayers" api-key taxpayer) [:body :id])
        path        (str "/v1/taxpayers/" taxpayer-id "/certificates")
        certificate {:pfx       (.encodeToString (java.util.Base64/getEncoder) (pfx/create {:cnpj "12ABC34501DE35"}))
                     :password  pfx/password
                     :can_query true
                     :can_sign  true}
        worker      (system/start! :worker {:certificates (custody/worker-config)
                                            :archive (custody/archive-config) :db           database/*config*
                                            :worker       {:id                    "teste"
                                                           :heartbeat-interval-ms 1000
                                                           :concurrency           2
                                                           :poll-interval-ms      50
                                                           :lock-timeout-ms       60000}})]
    (try
      (let [{:keys [status body]} (request "POST" path api-key certificate)
            certificate-path      (str path "/" (:id body))
            shown                 #(request "GET" certificate-path api-key nil)]
        (is (= [202 "pending"] [status (:status body)]))
        (is (wait/until #(= "active" (get-in (shown) [:body :status]))) "conferido pelo worker")
        (is (not (str/includes? (pr-str (shown)) pfx/password)))
        (testing "outro cliente não vê, envia nem revoga"
          (is (= [404 404 404] (map :status [(request "GET" certificate-path other nil)
                                             (request "POST" path other certificate)
                                             (request "DELETE" certificate-path other nil)])))
          (is (= "active" (get-in (shown) [:body :status]))))
        (is (= [200 "revoked"] ((juxt :status (comp :status :body)) (request "DELETE" certificate-path api-key nil)))))
      (testing "envios inválidos não repetem a senha na resposta"
        (doseq [change [{:pfx "não é base64"} {:pfx ""} {:password nil} {:can_sign "sim"}
                        {:can_sign false :can_query false} {:extra 1}]
                :let   [response (request "POST" path api-key (merge certificate change))]]
          (is (= 422 (:status response)) (pr-str change))
          (is (not (str/includes? (pr-str response) pfx/password)))))
      (finally (system/stop! worker)))))

(defn- send-issuance [api-key headers body]
  (let [builder  (reduce-kv #(.header ^java.net.http.HttpRequest$Builder %1 %2 %3)
                            (HttpRequest/newBuilder (URI. (str *base-url* "/v1/issuances")))
                            (merge {"Authorization" (str "Bearer " api-key) "Content-Type" "application/json"} headers))
        response ^HttpResponse (.send (HttpClient/newHttpClient)
                                      (.build (.POST builder (HttpRequest$BodyPublishers/ofString (json/write-str body))))
                                      (HttpResponse$BodyHandlers/ofString))]
    (is (empty? (openapi/response-problems "POST" "/v1/issuances" (.statusCode response) (json/read-str (.body response)))))
    {:status (.statusCode response) :body (json/read-str (.body response) :key-fn keyword)}))

(deftest issuances
  (issuer/with-sefin *ds*
    (fn [{:keys [deps notes]}]
      (let [{:keys [api-key taxpayer-id]} (update (issuer/create! *ds*) :api-key secret/reveal)
            other   (:api-key (create-client!))
            headers {"Idempotency-Key" "pedido-1" "Kubo-Environment" "homologation"}
            body    {:taxpayer_id     (str taxpayer-id)
                     :competence_date "2026-12-29"
                     :service         {:national_tax_code "010101" :description "Desenvolvimento" :municipality_code "3550308"}
                     :amounts         {:service 1500.5}
                     :iss             {:taxation "taxable"}}
            worker  (system/start! :worker {:certificates (custody/worker-config)
                                            :sefin        (:sefin deps)
                                            :archive (custody/archive-config) :db           database/*config*
                                            :worker       {:id "teste" :heartbeat-interval-ms 1000 :concurrency 2
                                                           :poll-interval-ms 50 :lock-timeout-ms 60000}})]
        (try
          (testing "cabeçalhos obrigatórios"
            (is (= "invalid_environment" (code (send-issuance api-key (dissoc headers "Kubo-Environment") body))))
            (is (= "invalid_idempotency_key" (code (send-issuance api-key (dissoc headers "Idempotency-Key") body)))))
          (is (= 404 (:status (send-issuance other headers body))) "contribuinte de outro cliente")
          (is (= 422 (:status (send-issuance api-key headers (assoc body :desconhecido 1)))))
          (let [{:keys [status body]} (send-issuance api-key headers body)
                path  (str "/v1/issuances/" (:id body))
                shown #(request "GET" path api-key nil)]
            (is (= [202 "received" "homologation"] [status (:status body) (:environment body)]))
            (is (wait/until #(= "authorized" (get-in (shown) [:body :status]))))
            (is (= 409 (:status (send-issuance api-key headers {:taxpayer_id     (str taxpayer-id) :competence_date "2026-12-28"
                                                                :service         {:national_tax_code "010101" :description "Outro" :municipality_code "3550308"}
                                                                :amounts         {:service 1} :iss {:taxation "taxable"}}))))
            (let [response ^HttpResponse (.send (HttpClient/newHttpClient)
                                                (.build (.header (HttpRequest/newBuilder (URI. (str *base-url* path "/xml")))
                                                                 "Authorization" (str "Bearer " api-key)))
                                                (HttpResponse$BodyHandlers/ofString))]
              (is (= [200 "application/xml"] [(.statusCode response) (.orElse (.firstValue (.headers response) "content-type") nil)]))
              (is (= (String. ^bytes (:xml (first (vals @notes))) "UTF-8") (.body response))))
            (is (= [404 404] (map :status [(request "GET" path other nil) (request "GET" (str path "/xml") other nil)])))
            (testing "nota só no R2, que não responde"
              (let [note [:= :id {:select [:xml-id] :from :issuance-documents :where [:= :kind "nfse"]}]
                    [{:keys [content]}] (query/run! *ds* {:select [:content] :from :archived-xmls :where note})
                    save! #(query/run! *ds* {:update :archived-xmls :set {:content % :archived-at (when-not % [:now])} :where note})]
                (save! nil)
                (is (= [503 "archive_unavailable"] ((juxt :status (comp :code :error :body)) (request "GET" (str path "/xml") api-key nil))))
                (save! content)))
            (testing "cancelamento"
              (let [cancel #(request "POST" (str path "/cancel") %1 %2)
                    reason {:reason "issuance_error" :description "Valor informado errado"}]
                (is (= 404 (:status (cancel other reason))))
                (is (= 422 (:status (cancel api-key (assoc reason :description "curto")))))
                (is (= [202 "cancel-requested"] ((juxt :status (comp :status :body)) (cancel api-key reason))))
                (is (wait/until #(= "canceled" (get-in (shown) [:body :status]))))
                (is (= "registered" (get-in (shown) [:body :cancellation :status])))
                (is (= [202 "canceled"] ((juxt :status (comp :status :body)) (cancel api-key reason))) "repetir não é erro")
                (is (= 404 (:status (request "GET" (str path "/cancellation/xml") other nil)))))))
          (finally (system/stop! worker)))))))
