(ns kubo-nfse.modules.issuance-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing use-fixtures]]
   [kubo-nfse.integrations.sefin.submit-dps :as sefin]
   [kubo-nfse.modules.certificates.commands.revoke-certificate :as revoke-certificate]
   [kubo-nfse.modules.issuance.commands.request-issuance :as request-issuance]
   [kubo-nfse.modules.issuance.commands.resume-issuances :as resume-issuances]
   [kubo-nfse.modules.issuance.commands.sign-dps :as sign-dps]
   [kubo-nfse.modules.issuance.commands.submit-dps :as submit-dps]
   [kubo-nfse.modules.issuance.queries.get-document :as get-document]
   [kubo-nfse.modules.issuance.queries.get-issuance :as get-issuance]
   [kubo-nfse.modules.taxpayers.commands.update-taxpayer :as update-taxpayer]
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.support.custody :as custody]
   [kubo-nfse.support.database :as database :refer [*ds*]]
   [kubo-nfse.support.issuance :refer [full-request minimal-request]]
   [kubo-nfse.support.issuer :as issuer]))

(use-fixtures :each database/with-migrated-database)

(defn- request-issuance! [owner & {:as changes}]
  (request-issuance/execute {:ds *ds*} (merge {:environment     "homologation"
                                               :idempotency-key "pedido-1"
                                               :request         minimal-request}
                                              (select-keys owner [:api-client-id :taxpayer-id])
                                              changes)))

(defn- new-issuance! [owner & {:as changes}]
  (get-in (request-issuance! owner changes) [:ok :id]))

(defn- sign! [id]
  (sign-dps/execute (custody/deps *ds*) {:issuance-id id}))

(defn- submit! [{:keys [deps]} id]
  (submit-dps/execute deps {:issuance-id id}))

(defn- shown [owner id]
  (:ok (get-issuance/execute {:ds *ds*} (assoc owner :issuance-id id))))

(defn- signed-dps [owner id]
  (:ok (get-document/execute (custody/deps *ds*) (assoc owner :issuance-id id :kind "dps"))))

(defn- rows [table]
  (query/run! *ds* {:select [:*] :from table}))

(defn- history []
  (map :to-status (sort-by :id (rows :issuance-events))))

(defn- notifications []
  (->> (rows :outbox-events)
       (sort-by :id)
       (filter #(str/starts-with? (:type %) "issuance."))
       (map (juxt :type (comp #(dissoc % :issuance_id :taxpayer_id :environment) jsonb/decode :payload)))))

(defn- methods-called [{:keys [requests]}]
  (map :method @requests))

(defn- fail-when [method response]
  (fn [request respond!]
    (if (= method (:method request)) response (respond!))))

(defn- issued-but-answer-lost [request respond!]
  (cond-> (respond!) (= "POST" (:method request)) (assoc :truncate? true)))

(deftest authorized
  (issuer/with-sefin *ds*
    (fn [sefin]
      (let [owner (issuer/create! *ds*)
            id    (new-issuance! owner :request full-request)]
        (is (= "received" (:status (shown owner id))))
        (is (= {:error {:code :document-not-available}} (get-document/execute (custody/deps *ds*) (assoc owner :issuance-id id :kind "nfse"))))
        (sign! id)
        (submit! sefin id)
        (let [{:keys [status access-key nfse-number number]} (shown owner id)
              note (first (vals @(:notes sefin)))]
          (is (= ["authorized" "77" 1 (:access-key note)] [status nfse-number number access-key]))
          (is (= (seq (:xml note)) (seq (:ok (get-document/execute (custody/deps *ds*) (assoc owner :issuance-id id :kind "nfse"))))))
          (is (= ["received" "signed" "sent" "authorized"] (history)))
          (is (= [["issuance.authorized" {:access_key access-key :nfse_number "77"}]] (notifications))))
        (testing "jobs repetidos não fazem nada"
          (sign! id)
          (submit! sefin id)
          (is (= ["POST"] (methods-called sefin)))
          (is (= 1 (count (notifications)))))
        (is (= ["sign_dps" "mtls_sefin"] (map :purpose (sort-by :id (rows :certificate-usage)))))))))

(deftest refused-requests
  (let [owner (issuer/create! *ds*)
        code  #(get-in (request-issuance! owner %) [:error :code])]
    (doseq [key [nil "" "com espaço" (apply str (repeat 201 "a")) "acentuação"]]
      (is (= :invalid-idempotency-key (code {:idempotency-key key})) (pr-str key)))
    (is (= :invalid-input (code {:request (dissoc minimal-request :service)})))
    (is (= :invalid-input (code {:request (assoc minimal-request :series 0)})))
    (is (= :invalid-input (code {:request (assoc minimal-request :simples-apuration "all_in_simples")})) "regra fiscal")
    (is (= :taxpayer-not-found (code {:taxpayer-id nil})))
    (is (= :taxpayer-not-found (code {:api-client-id (random-uuid)})))
    (is (= [] (rows :issuances) (rows :dps-counters)) "nenhum número gasto")
    (testing "sem certificado"
      (let [id (new-issuance! owner)]
        (revoke-certificate/execute {:ds *ds*} owner)
        (is (= :no-signing-certificate (code {:idempotency-key "pedido-2"})))
        (is (= id (new-issuance! owner)) "repetir um pedido aceito continua funcionando")))))

(deftest idempotency
  (let [owner (issuer/create! *ds*)
        id    (new-issuance! owner)]
    (is (= id (new-issuance! owner)))
    (is (= id (new-issuance! owner :request (assoc-in minimal-request [:amounts :service] 1500.50M))) "mesmo valor")
    (is (= {:error {:code :idempotency-key-reused}}
           (request-issuance! owner :request (assoc-in minimal-request [:amounts :service] 1M))))
    (is (not= id (new-issuance! owner :environment "production")) "ambientes separados")
    (testing "pedidos simultâneos com a mesma chave"
      (let [ids (->> (repeatedly 10 #(future (new-issuance! owner :idempotency-key "simultaneo"))) doall (map deref))]
        (is (= 1 (count (set ids))))
        (is (every? some? ids))
        (is (= 3 (count (rows :issuances))))))))

(deftest numbering
  (let [a       (issuer/create! *ds*)
        b       (issuer/create! *ds*)
        numbers (->> (range 20)
                     (mapv #(future (request-issuance! (if (even? %) a b) :idempotency-key (str "n" %))))
                     (map (comp :number :ok deref)))]
    (is (= (range 1 21) (sort numbers)) "a mesma empresa em dois clientes não repete nem pula número")
    (is (= [1 1] (map (comp :number :ok) [(request-issuance! a :idempotency-key "p" :environment "production")
                                          (request-issuance! a :idempotency-key "s" :request (assoc minimal-request :series 2))])))))

(deftest answer-lost-after-issuing
  (issuer/with-sefin *ds*
    (fn [{:keys [override] :as sefin}]
      (let [owner (issuer/create! *ds*)
            id    (new-issuance! owner)]
        (sign! id)
        (reset! override issued-but-answer-lost)
        (is (= {:error {:code :unknown-result}} (submit! sefin id)))
        (is (= "retrying" (:status (shown owner id))))
        (is (= [] (notifications)) "o cliente não é avisado de falha")
        (testing "a Sefin fora do ar: não reenvia"
          (reset! override (constantly {:status 503}))
          (is (= {:error {:code :unavailable}} (submit! sefin id)))
          (is (= ["POST" "GET"] (methods-called sefin))))
        (testing "a nota é encontrada"
          (reset! override (fn [_ respond!] (respond!)))
          (submit! sefin id)
          (is (= "authorized" (:status (shown owner id))))
          (is (= 1 (count (filter #{"POST"} (methods-called sefin)))) "enviada uma única vez")
          (is (= 1 (count @(:notes sefin)))))))))

(deftest worker-crash-while-sending
  (issuer/with-sefin *ds*
    (fn [{:keys [deps] :as sefin}]
      (let [owner (issuer/create! *ds*)
            id    (new-issuance! owner)]
        (sign! id)
        (with-redefs [sefin/submit-dps! (fn [& _] (throw (Error. "queda")))]
          (is (thrown? Error (submit-dps/execute deps {:issuance-id id}))))
        (is (= "sent" (:status (shown owner id))))
        (submit! sefin id)
        (is (= ["GET" "POST"] (methods-called sefin)) "consulta antes de enviar")
        (is (= "authorized" (:status (shown owner id))))))))

(deftest signed-dps-unavailable
  (issuer/with-sefin *ds*
    (fn [{:keys [deps] :as sefin}]
      (let [owner (issuer/create! *ds*)
            id    (new-issuance! owner)]
        (sign! id)
        (query/run! *ds* {:update :archived-xmls :set {:content nil :archived-at [:now]}})
        (is (= {:error {:code :archive-unavailable}} (submit! sefin id)) "já está no R2, que não responde")
        (is (= "signed" (:status (shown owner id))) "tenta de novo depois, sem falhar")
        (is (= [] (methods-called sefin)))
        (is (= 1 (count (query/run! (:ds deps) {:select [:id] :from :jobs :where [:and [:= :kind "archive_xml"] [:> :run-at [:now]]]})))
            "por isso a DPS só vai para o R2 um dia depois")))))

(deftest rejected
  (issuer/with-sefin *ds*
    (fn [{:keys [override] :as sefin}]
      (let [owner (issuer/create! *ds*)
            id    (new-issuance! owner)]
        (sign! id)
        (reset! override (fail-when "POST" (issuer/refusal "E0600")))
        (submit! sefin id)
        (is (= ["rejected" [{:code "E0600" :description "Motivo" :details nil}]]
               ((juxt :status :rejection) (shown owner id))))
        (is (= ["issuance.rejected"] (map first (notifications))))))))

(deftest number-already-used
  (issuer/with-sefin *ds*
    (fn [{:keys [notes override] :as sefin}]
      (let [owner   (issuer/create! *ds*)
            ours    (new-issuance! owner)
            theirs  (new-issuance! owner :idempotency-key "pedido-2")
            dps-xml #(signed-dps owner %)
            add!    #(swap! notes assoc (:dps-id %) %)]
        (run! sign! [ours theirs])
        (testing "a nota é desta DPS: um envio anterior já tinha dado certo"
          (add! (issuer/note (dps-xml ours)))
          (submit! sefin ours)
          (is (= "authorized" (:status (shown owner ours)))))
        (testing "a nota é de outro sistema"
          (add! (issuer/note (.getBytes (str/replace (String. ^bytes (dps-xml theirs) "UTF-8") "<verAplic>kubo_nfse" "<verAplic>outro") "UTF-8")))
          (submit! sefin theirs)
          (is (= ["rejected" "dps_number_taken" nil]
                 ((juxt :status (comp :code first :rejection) :access-key) (shown owner theirs)))))
        (testing "a Sefin diz que existe, mas a consulta não responde"
          (let [id (new-issuance! owner :idempotency-key "pedido-3")]
            (sign! id)
            (reset! override (fn [{:keys [method]} _] (if (= "POST" method) (issuer/refusal "E0014") {:status 500})))
            (is (= {:error {:code :unknown-result}} (submit! sefin id)))
            (is (= "retrying" (:status (shown owner id))))))))))

(deftest certificate-problems
  (issuer/with-sefin *ds*
    (fn [{:keys [override] :as sefin}]
      (let [owner   (issuer/create! *ds*)
            create! #(new-issuance! owner :idempotency-key %)
            state   #((juxt :status :failure-reason) (shown owner %))
            [refused uncertain unsent unsigned] (map create! ["a" "b" "c" "d"])]
        (run! sign! [refused uncertain unsent])
        (testing "recusado no primeiro envio: nada foi emitido"
          (reset! override (constantly {:status 403}))
          (submit! sefin refused)
          (is (= ["failed" "certificate_refused"] (state refused))))
        (testing "recusado depois de um envio sem resposta: a nota pode existir"
          (reset! override (fail-when "POST" {:status 500}))
          (submit! sefin uncertain)
          (reset! override (fail-when "POST" {:status 403}))
          (submit! sefin uncertain)
          (is (= ["retrying" nil] (state uncertain))))
        (revoke-certificate/execute {:ds *ds*} owner)
        (sign! unsigned)
        (run! #(submit! sefin %) [unsent uncertain])
        (is (= ["failed" "certificate_unavailable"] (state unsigned) (state unsent)))
        (is (= ["retrying" nil] (state uncertain)))))))

(deftest taxpayer-changes-do-not-affect-accepted-requests
  (let [owner (issuer/create! *ds*)
        id    (new-issuance! owner)]
    (update-taxpayer/execute {:ds *ds*} (assoc owner :changes {:municipality-code "3304557"}))
    (sign! id)
    (is (str/includes? (String. ^bytes (signed-dps owner id) "UTF-8") "<cLocEmi>3550308</cLocEmi>"))))

(deftest nothing-is-abandoned
  (let [owner  (issuer/create! *ds*)
        [a b]  (map #(new-issuance! owner :idempotency-key %) ["a" "b"])
        resume #(get-in (resume-issuances/execute {:ds *ds*} {:idle-ms %}) [:ok :resumed])]
    (sign! b)
    (is (= [] (resume 0)) "ainda têm job na fila")
    (query/run! *ds* {:update :jobs :set {:state "dead"}})
    (is (= [] (resume 60000)) "recentes")
    (is (= #{a b} (set (resume 0))))
    (is (= #{"sign_dps" "submit_dps"} (set (map :kind (query/run! *ds* {:select [:kind] :from :jobs
                                                                        :where  [:and [:= :state "available"] [:<> :unique-key nil]]})))))
    (is (= [] (resume 0)))))

(deftest history-is-append-only
  (new-issuance! (issuer/create! *ds*))
  (doseq [statement [{:update :issuance-events :set {:to-status "x"}} {:delete-from :issuance-events}]]
    (is (thrown-with-msg? Exception #"só aceita inserção" (query/run! *ds* statement)))))
