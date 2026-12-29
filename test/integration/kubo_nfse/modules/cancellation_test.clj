(ns kubo-nfse.modules.cancellation-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing use-fixtures]]
   [kubo-nfse.integrations.sefin.payload :as payload]
   [kubo-nfse.modules.certificates.commands.revoke-certificate :as revoke-certificate]
   [kubo-nfse.modules.issuance.commands.cancel-nfse :as cancel-nfse]
   [kubo-nfse.modules.issuance.commands.request-cancellation :as request-cancellation]
   [kubo-nfse.modules.issuance.commands.request-issuance :as request-issuance]
   [kubo-nfse.modules.issuance.commands.resume-issuances :as resume-issuances]
   [kubo-nfse.modules.issuance.commands.sign-dps :as sign-dps]
   [kubo-nfse.modules.issuance.commands.submit-dps :as submit-dps]
   [kubo-nfse.modules.issuance.queries.get-document :as get-document]
   [kubo-nfse.modules.issuance.queries.get-issuance :as get-issuance]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.support.database :as database :refer [*ds*]]
   [kubo-nfse.support.issuance :refer [minimal-request]]
   [kubo-nfse.support.issuer :as issuer]))

(use-fixtures :each database/with-migrated-database)

(def ^:private cancellation {:reason "issuance_error" :description "Valor informado errado"})

(defn- with-authorized
  "Chama `(f contexto)` com uma nota já autorizada na Sefin falsa."
  [f]
  (issuer/with-sefin *ds*
    (fn [{:keys [deps requests] :as sefin}]
      (let [owner (issuer/create! *ds*)
            id    (get-in (request-issuance/execute deps {:api-client-id   (:api-client-id owner)
                                                          :taxpayer-id     (:taxpayer-id owner)
                                                          :environment     "homologation"
                                                          :idempotency-key "pedido-1"
                                                          :request         minimal-request})
                          [:ok :id])]
        (sign-dps/execute deps {:issuance-id id})
        (submit-dps/execute deps {:issuance-id id})
        (reset! requests [])
        (f (assoc sefin :owner owner :id id))))))

(defn- request! [{:keys [deps owner id]} & {:as changes}]
  (request-cancellation/execute deps (assoc owner :issuance-id id :cancellation (merge cancellation changes))))

(defn- cancel! [{:keys [deps id]}]
  (cancel-nfse/execute deps {:issuance-id id}))

(defn- state [{:keys [deps owner id]}]
  (let [{:keys [status cancellation]} (:ok (get-issuance/execute deps (assoc owner :issuance-id id)))]
    [status (:status cancellation)]))

(defn- event-xml [{:keys [deps owner id]}]
  (:ok (get-document/execute deps (assoc owner :issuance-id id :kind "cancellation"))))

(defn- last-notification []
  (:type (last (sort-by :id (query/run! *ds* {:select [:*] :from :outbox-events})))))

(defn- called [{:keys [requests]}]
  (map :method @requests))

(deftest canceled
  (with-authorized
    (fn [{:keys [requests] :as context}]
      (is (= ["authorized" nil] (state context)))
      (is (= "cancel-requested" (get-in (request! context) [:ok :status])))
      (request! context)
      (cancel! context)
      (is (= ["canceled" "registered"] (state context)))
      (is (= "issuance.canceled" (last-notification)))
      (is (str/includes? (String. ^bytes (event-xml context) "UTF-8") "<xMotivo>Valor informado errado</xMotivo>"))
      (testing "repetir não faz nada"
        (cancel! context)
        (is (= "canceled" (get-in (request! context) [:ok :status])))
        (is (= ["POST"] (called context)))
        (is (= 1 (count (query/run! *ds* {:select [:*] :from :cancellations})))))
      (is (re-matches #"/SefinNacional/nfse/[0-9A-Z]{50}/eventos" (:path (first @requests))))
      (is (= ["sign_event" "mtls_sefin"]
             (map :purpose (drop 2 (sort-by :id (query/run! *ds* {:select [:*] :from :certificate-usage})))))))))

(deftest simultaneous-requests
  (with-authorized
    (fn [context]
      (let [results (->> (repeatedly 8 #(future (request! context))) doall (map deref))]
        (is (= #{"cancel-requested"} (set (map (comp :status :ok) results))))
        (is (= 1 (count (query/run! *ds* {:select [:*] :from :cancellations}))))))))

(deftest refused-requests
  (with-authorized
    (fn [{:keys [deps owner] :as context}]
      (doseq [change [{:reason "x"} {:description "curto"} {:description (str "curto" (apply str (repeat 20 " ")))} {:extra 1}]]
        (is (= :invalid-input (get-in (request! context change) [:error :code])) (pr-str change)))
      (testing "nota ainda não autorizada"
        (let [id (get-in (request-issuance/execute deps {:api-client-id (:api-client-id owner) :taxpayer-id (:taxpayer-id owner)
                                                         :environment "homologation" :idempotency-key "pedido-2"
                                                         :request minimal-request}) [:ok :id])]
          (is (= {:error {:code :issuance-not-authorized}} (request! (assoc context :id id))))))
      (is (= {:error {:code :issuance-not-found}} (request! (assoc-in context [:owner :api-client-id] (random-uuid)))))
      (revoke-certificate/execute deps owner)
      (is (= {:error {:code :no-signing-certificate}} (request! context)))
      (is (= ["authorized" nil] (state context))))))

(deftest answer-lost-after-canceling
  (with-authorized
    (fn [{:keys [override] :as context}]
      (request! context)
      (reset! override (fn [_ respond!] (assoc (respond!) :truncate? true)))
      (is (= {:error {:code :unknown-result}} (cancel! context)))
      (is (= ["cancel-requested" "requested"] (state context)))
      (testing "a Sefin recusa por já estar cancelada, mas a consulta falha"
        (reset! override (fn [{:keys [method]} respond!] (if (= "GET" method) {:status 500} (respond!))))
        (is (= {:error {:code :unavailable}} (cancel! context)))
        (is (= ["cancel-requested" "requested"] (state context))))
      (testing "a consulta confirma"
        (reset! override (fn [_ respond!] (respond!)))
        (cancel! context)
        (is (= ["canceled" "registered"] (state context)))
        (is (some? (event-xml context)))))))

(deftest rejected-and-requested-again
  (with-authorized
    (fn [{:keys [override deps owner id] :as context}]
      (request! context)
      (reset! override (fn [{:keys [method]} respond!] (if (= "POST" method) (issuer/refusal "E9") (respond!))))
      (cancel! context)
      (is (= ["authorized" "rejected"] (state context)) "a nota continua válida")
      (is (= "issuance.cancellation_rejected" (last-notification)))
      (is (= "E9" (get-in (get-issuance/execute deps (assoc owner :issuance-id id)) [:ok :cancellation :rejection 0 :code])))
      (is (nil? (event-xml context)))
      (reset! override (fn [_ respond!] (respond!)))
      (request! context)
      (cancel! context)
      (is (= ["canceled" "registered"] (state context))))))

(deftest event-listed-in-the-other-format
  (with-authorized
    (fn [{:keys [override] :as context}]
      (request! context)
      (reset! override (fn [{:keys [method]} _]
                         (if (= "POST" method)
                           (issuer/refusal "E0840")
                           {:status 200 :body (str "{\"eventos\":[{\"arquivoXml\":\"" (payload/encode (.getBytes "<evento/>")) "\"}]}")})))
      (cancel! context)
      (is (= ["canceled" "registered"] (state context)))
      (is (= "<evento/>" (String. ^bytes (event-xml context)))))))

(deftest certificate-problems
  (with-authorized
    (fn [{:keys [override deps owner] :as context}]
      (testing "recusado no primeiro envio: a nota não foi cancelada"
        (request! context)
        (reset! override (constantly {:status 403}))
        (cancel! context)
        (is (= ["authorized" "failed"] (state context)))
        (is (= "issuance.cancellation_failed" (last-notification))))
      (testing "sem resposta antes: ela pode estar cancelada"
        (request! context)
        (reset! override (constantly {:status 500}))
        (cancel! context)
        (reset! override (constantly {:status 403}))
        (is (= {:error {:code :certificate-refused}} (cancel! context)))
        (revoke-certificate/execute deps owner)
        (is (= {:error {:code :no-active-certificate}} (cancel! context)))
        (is (= ["cancel-requested" "requested"] (state context))))
      (testing "nunca é abandonada"
        (query/run! *ds* {:update :jobs :set {:state "dead"}})
        (is (= [(:id context)] (get-in (resume-issuances/execute deps {:idle-ms 0}) [:ok :resumed])))
        (is (= ["cancel_nfse"] (map :kind (query/run! *ds* {:select [:kind] :from :jobs :where [:= :state "available"]}))))))))
