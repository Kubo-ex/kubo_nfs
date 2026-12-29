(ns kubo-nfse.api-v1-test
  "Contrato HTTP, com o processo `api` de verdade."
  (:require
   [clojure.data.json :as json]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing use-fixtures]]
   [kubo-nfse.modules.api-clients.commands.disable-client :as disable-client]
   [kubo-nfse.modules.api-clients.commands.register-client :as register-client]
   [kubo-nfse.modules.api-clients.commands.rotate-api-key :as rotate-api-key]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.secret :as secret]
   [kubo-nfse.support.database :as database :refer [*ds*]]
   [kubo-nfse.system :as system])
  (:import
   (java.net URI)
   (java.net.http HttpClient HttpRequest HttpRequest$BodyPublishers HttpResponse HttpResponse$BodyHandlers)
   (org.eclipse.jetty.server Server ServerConnector)))

(def ^:dynamic *base-url* nil)

(defn- with-api
  ([f] (with-api "homologation" f))
  ([environment f]
   (let [system (system/start! :api {:environment environment
                                     :db          database/*config*
                                     :http        {:host "127.0.0.1" :port 0}})
         port   (.getLocalPort ^ServerConnector (first (.getConnectors ^Server (::system/http system))))]
     (try
       (binding [*base-url* (str "http://127.0.0.1:" port)] (f))
       (finally (system/stop! system))))))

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
    {:status (.statusCode response)
     :body   (json/read-str (.body response) :key-fn keyword)}))

(defn- create-client! []
  (-> (register-client/execute {:ds *ds*} {:name "Teste"}) :ok (update :api-key secret/reveal)))

(def ^:private taxpayer
  {:document          "12.ABC.345/01DE-35"
   :legal_name        "Empresa Fictícia Ltda"
   :municipality_code "3550308"
   :simples_nacional  "me_epp"
   :environment       "homologation"})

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
      (let [new-key (-> (rotate-api-key/execute {:ds *ds*} {:api-client-id id}) :ok :api-key secret/reveal)]
        (is (= [401 404] [(status api-key) (status new-key)]))
        (testing "cliente desativado"
          (disable-client/execute {:ds *ds*} {:api-client-id id})
          (is (= 401 (status new-key)))
          (is (= {:error {:code :api-client-not-found}}
                 (rotate-api-key/execute {:ds *ds*} {:api-client-id id}))))))))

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
            :special_tax_regime     "none"
            :environment            "homologation"}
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
    (is (= #{:document :legal_name :municipality_code :simples_nacional :environment}
           (set (keys (details {})))))
    (is (= {:document ["CPF ou CNPJ inválido"]} (details (assoc taxpayer :document "11222333000182"))))
    (is (= {:document ["CPF ou CNPJ inválido"]} (details (assoc taxpayer :document ""))))
    (is (= {:document ["CPF ou CNPJ inválido"]} (details (assoc taxpayer :document 123))))
    (is (= {:apelido ["campo desconhecido"]} (details (assoc taxpayer :apelido "x"))))
    (is (= {:legal_name ["texto de 1 a 300 caracteres, sem caracteres de controle"]} (details (assoc taxpayer :legal_name "  "))))
    (is (= [:simples_nacional] (keys (details (assoc taxpayer :simples_nacional "sim")))))))

(deftest production-taxpayers-need-a-production-instance
  (let [{:keys [api-key]} (create-client!)
        register #(request "POST" "/v1/taxpayers" api-key (assoc taxpayer :environment "production"))]
    (is (= "environment_not_allowed" (code (register))))
    (with-api "production" #(is (= 201 (:status (register)))))))

(deftest update-taxpayer
  (let [{:keys [api-key]} (create-client!)
        id    (get-in (request "POST" "/v1/taxpayers" api-key
                               (assoc taxpayer :municipal_registration "123")) [:body :id])
        path  (str "/v1/taxpayers/" id)
        shown #(:body (request "GET" path api-key nil))
        before (shown)]
    (is (= {:status 200 :body {:id id}}
           (request "PATCH" path api-key {:simples_nacional "not_opted" :municipal_registration nil})))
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
