(ns kubo-nfse.openapi-test
  "A documentação não pode ficar diferente do código."
  (:require
   [clojure.data.json :as json]
   [clojure.java.io :as io]
   [clojure.set :as set]
   [clojure.string :as str]
   [clojure.walk :as walk]
   [clojure.test :refer [deftest is testing]]
   [kubo-nfse.modules.api-clients.commands.register-client :as register-client]
   [kubo-nfse.modules.certificates.commands.submit-certificate :as submit-certificate]
   [kubo-nfse.modules.events.commands.configure-webhook :as configure-webhook]
   [kubo-nfse.modules.issuance.commands.request-cancellation :as request-cancellation]
   [kubo-nfse.modules.issuance.domain.request :as request]
   [kubo-nfse.modules.municipalities.commands.save-municipality :as save-municipality]
   [kubo-nfse.modules.taxpayers.commands.register-taxpayer :as register-taxpayer]
   [kubo-nfse.modules.taxpayers.commands.update-taxpayer :as update-taxpayer]
   [kubo-nfse.support.openapi :as openapi]
   [kubo-nfse.system :as system]
   [malli.core :as m]
   [reitit.core :as reitit]
   [reitit.ring :as ring]))

(def ^:private methods-with-body #{"get" "post" "put" "patch" "delete"})

(deftest every-route-is-documented
  (let [served     (for [[path data] (reitit/routes (ring/router (#'system/routes {})))
                         method      (keys data)
                         :when       (and (methods-with-body (name method))
                                          (not (re-find #"^/(docs|openapi)" path)))]
                     [(name method) (str/replace path #":([a-z-]+)" #(str "{" (str/replace (second %) "-" "_") "}"))])
        documented (for [[path operations] (get @openapi/spec "paths")
                         method            (filter methods-with-body (keys operations))]
                     [method path])]
    (is (= #{} (set/difference (set served) (set documented))) "servidas e não documentadas")
    (is (= #{} (set/difference (set documented) (set served))) "documentadas e não servidas")))

(defn- shape
  "Campos, obrigatoriedade e opções de um esquema malli, para comparar com o JSON Schema."
  [schema]
  (let [schema (m/schema schema)]
    (case (m/type schema)
      :map            (into {} (for [[k properties child] (m/children schema)]
                                 [(str/replace (name k) "-" "_") [(not (:optional properties)) (shape child)]]))
      (:and :maybe)   (shape (first (m/children schema)))
      :enum           (set (m/children schema))
      nil)))

(defn- documented-shape [schema]
  (let [{:strs [properties required enum]} (openapi/resolve-ref schema)]
    (cond
      properties (into {} (for [[k child] properties]
                            [k [(boolean (some #{k} required)) (documented-shape child)]]))
      enum       (set enum))))

(def ^:private inputs
  {"ClientInput"       @#'register-client/Input
   "TaxpayerInput"     @#'register-taxpayer/Input
   "TaxpayerChanges"   @#'update-taxpayer/Changes
   "CertificateInput"  @#'submit-certificate/Input
   "MunicipalityInput" @#'save-municipality/Input
   "WebhookInput"      (@#'configure-webhook/input-schema false)
   "CancellationInput" @#'request-cancellation/Input
   "IssuanceInput"     request/Schema})

(deftest request-bodies-match-the-validation
  (doseq [[schema-name schema] inputs]
    (is (= (shape schema)
           (dissoc (documented-shape {"$ref" (str "#/components/schemas/" schema-name)})
                   (when (= "IssuanceInput" schema-name) "taxpayer_id")))
        schema-name)))

(defn- kebab-keys [value]
  (json/read-str (json/write-str value) :key-fn #(keyword (str/replace % "_" "-")) :bigdec true))

(deftest examples-are-accepted
  (let [checked (for [[path operations] (get @openapi/spec "paths")
                      [_ operation]     (filter (comp map? val) operations)
                      :let              [{:strs [schema example]} (get-in operation ["requestBody" "content" "application/json"])]
                      :when             schema]
                  (let [schema-name (last (str/split (get schema "$ref") #"/"))]
                    (is (empty? (openapi/problems schema example)) path)
                    (is (m/validate (inputs schema-name) (cond-> (kebab-keys example)
                                                           (= "IssuanceInput" schema-name) (dissoc :taxpayer-id)))
                        path)
                    schema-name))]
    (is (= (set (keys inputs)) (set checked)))))

(deftest references-exist
  (testing "todo $ref aponta para algo"
    (let [references (atom #{})]
      (walk/postwalk #(do (when-let [r (and (map? %) (get % "$ref"))] (swap! references conj r)) %) @openapi/spec)
      (is (seq @references))
      (doseq [r @references]
        (is (some? (openapi/resolve-ref {"$ref" r})) r)))))

(deftest page-uses-only-local-files
  (let [page    (slurp (io/resource "docs/index.html"))
        script  (second (re-find #"src=\"/docs/(scalar-[^\"]+)\"" page))]
    (is (some? (io/resource (str "docs/" script))))
    (is (not (re-find #"https?://" page)))
    (is (= {"telemetry" false "persistAuth" false}
           (select-keys (json/read-str (second (re-find #"(?s)data-configuration='(.*?)'" page)))
                        ["telemetry" "persistAuth"])))))
