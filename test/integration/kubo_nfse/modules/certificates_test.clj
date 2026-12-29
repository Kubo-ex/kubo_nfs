(ns kubo-nfse.modules.certificates-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing use-fixtures]]
   [kubo-nfse.integrations.vault.open :refer [open!]]
   [kubo-nfse.modules.api-clients.commands.register-client :as register-client]
   [kubo-nfse.modules.certificates.commands.activate-certificate :as activate-certificate]
   [kubo-nfse.modules.certificates.commands.revoke-certificate :as revoke-certificate]
   [kubo-nfse.modules.certificates.commands.submit-certificate :as submit-certificate]
   [kubo-nfse.modules.certificates.queries.get-certificate :as get-certificate]
   [kubo-nfse.modules.taxpayers.commands.register-taxpayer :as register-taxpayer]
   [kubo-nfse.platform.crypto.custody-keys :as custody-keys]
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.secret :as secret]
   [kubo-nfse.support.custody :as custody]
   [kubo-nfse.support.database :as database :refer [*ds*]]
   [kubo-nfse.support.pfx :as pfx])
  (:import
   (java.util Arrays Base64)))

(use-fixtures :each database/with-migrated-database)

(def ^:private cnpj "12ABC34501DE35")

(defn- create-taxpayer!
  ([] (create-taxpayer! cnpj))
  ([document]
   (let [client (get-in (register-client/execute {:ds *ds*} {:name "Teste"}) [:ok :id])]
     {:api-client-id client
      :taxpayer-id   (get-in (register-taxpayer/execute
                              (custody/deps *ds*)
                              {:api-client-id client
                               :taxpayer      {:document          document
                                               :legal-name        "Empresa Fictícia"
                                               :municipality-code "3550308"
                                               :simples-nacional  "not_opted"
                                               :environment       "homologation"}})
                             [:ok :id])})))

(defn- upload [options]
  (merge {:pfx       (.encodeToString (Base64/getEncoder) (pfx/create (or (:pfx options) {:cnpj cnpj})))
          :password  pfx/password
          :can-query true
          :can-sign  true}
         (dissoc options :pfx)))

(defn- submit! [owner options]
  (get-in (submit-certificate/execute (custody/deps *ds*) (assoc owner :certificate (upload options))) [:ok :id]))

(defn- activate! [id]
  (activate-certificate/execute (custody/deps *ds*) {:certificate-id id}))

(defn- shown [owner id]
  (:ok (get-certificate/execute {:ds *ds*} (assoc owner :certificate-id id))))

(defn- open-certificate!
  ([owner purpose] (open-certificate! owner purpose (:keyring (custody/deps *ds*))))
  ([owner purpose keyring]
   (open! *ds* keyring {:taxpayer-id (:taxpayer-id owner) :purpose purpose :reference "teste"})))

(defn- rows [table]
  (query/run! *ds* {:select [:*] :from table}))

(defn- events []
  (map (juxt :type (comp :reason jsonb/decode :payload)) (sort-by :id (rows :outbox-events))))

(defn- usage []
  (map (juxt :purpose :result) (sort-by :id (rows :certificate-usage))))

(defn- contains-bytes? [^bytes content ^bytes part]
  (some #(Arrays/equals content (int %) (int (+ % (alength part))) part 0 (alength part))
        (range (inc (- (alength content) (alength part))))))

(deftest submit-activate-and-use
  (let [owner (create-taxpayer!)
        id    (submit! owner {})]
    (is (= "pending" (:status (shown owner id))))
    (is (= {:error {:code :no-active-certificate}} (open-certificate! owner "sign_dps")))
    (activate! id)
    (let [certificate (shown owner id)]
      (is (= "active" (:status certificate)))
      (is (= "CN=EMPRESA FICTICIA" (:subject certificate)))
      (is (some? (:not-after certificate))))
    (is (= [["certificate.activated" nil]] (events)))
    (let [{:keys [private-key chain]} (:ok (open-certificate! owner "sign_dps"))]
      (is (= "RSA" (.getAlgorithm ^java.security.PrivateKey (secret/reveal private-key))))
      (is (= 1 (count chain))))
    (is (= [["sign_dps" "ok"]] (usage)))
    (testing "o job repetido não muda nada"
      (activate! id)
      (is (= 1 (count (events)))))))

(deftest nothing-readable-in-the-database
  (let [owner (create-taxpayer!)
        id    (submit! owner {})
        file  (pfx/create {:cnpj cnpj})
        parts [(Arrays/copyOfRange ^bytes file 100 132)
               (.getBytes ^String pfx/password)
               (.getBytes (subs (:pfx (upload {})) 100 140))]
        leaks (fn []
                (for [table  [:certificates :certificate-secrets :certificate-usage :jobs :outbox-events]
                      row    (rows table)
                      [column value] row
                      :let   [content (if (bytes? value) value (.getBytes (str value)))]
                      part   parts
                      :when  (contains-bytes? content part)]
                  [table column]))]
    (is (contains-bytes? file (first parts)) "a busca encontra o que procura")
    (is (= [] (leaks)) "antes da conferência")
    (activate! id)
    (is (= [] (leaks)) "depois da conferência")
    (is (nil? (:upload-enc (first (rows :certificates)))) "o envio é apagado")
    (is (not (str/includes? (pr-str (open-certificate! owner "sign_dps")) "PRIVATE")))))

(deftest rejections
  (let [owner (create-taxpayer!)
        good  (submit! owner {})]
    (activate! good)
    (doseq [[options reason] {{:password "errada"}                                   "wrong_password"
                              {:pfx {:cnpj "11222333000181"}}                        "different_holder"
                              {:pfx {:cnpj cnpj :start "-10d" :days 5}}              "expired"
                              {:pfx {:cnpj cnpj :start "+5d"}}                       "not_yet_valid"}
            :let [options (cond-> options (nil? (:pfx options)) (dissoc :pfx))
                  id      (submit! owner options)]]
      (activate! id)
      (is (= ["rejected" reason] ((juxt :status :rejection-reason) (shown owner id))))
      (is (= ["certificate.rejected" reason] (last (events)))))
    (is (= "active" (:status (shown owner good))) "um envio recusado não derruba o certificado em uso")
    (is (:ok (open-certificate! owner "sign_dps")))))

(deftest upload-sealed-for-another-worker
  (let [owner (create-taxpayer!)
        id    (submit! owner {})
        other (custody-keys/private-key (:upload-private-key (custody-keys/generate "k1")))]
    (activate-certificate/execute (assoc (custody/deps *ds*) :upload-private-key other) {:certificate-id id})
    (is (= "unreadable_upload" (:rejection-reason (shown owner id))))))

(deftest replacement
  (let [owner  (create-taxpayer!)
        first  (submit! owner {})
        _      (activate! first)
        second (submit! owner {:can-sign false})
        third  (submit! owner {})]
    (is (= ["active" "revoked" "pending"] (map #(:status (shown owner %)) [first second third])))
    (activate! second)
    (is (= "revoked" (:status (shown owner second))) "um envio substituído não é ativado")
    (activate! third)
    (is (= ["revoked" "revoked" "active"] (map #(:status (shown owner %)) [first second third])))
    (is (= [third] (map :certificate-id (rows :certificate-secrets))) "o conteúdo do anterior é apagado")))

(deftest revocation
  (let [owner  (create-taxpayer!)
        id     (submit! owner {})
        _      (activate! id)
        _      (open-certificate! owner "sign_dps")
        revoke #(revoke-certificate/execute {:ds *ds*} (assoc owner :certificate-id id))]
    (is (= "revoked" (get-in (revoke) [:ok :status])))
    (is (= [] (rows :certificate-secrets)))
    (is (= {:error {:code :no-active-certificate}} (open-certificate! owner "sign_dps")))
    (is (= [["sign_dps" "ok"]] (usage)) "o histórico permanece")
    (is (= "revoked" (get-in (revoke) [:ok :status])) "repetir não é erro")
    (testing "envio revogado antes da conferência"
      (let [pending (submit! owner {})]
        (revoke-certificate/execute {:ds *ds*} (assoc owner :certificate-id pending))
        (activate! pending)
        (is (= "revoked" (:status (shown owner pending))))
        (is (= [] (rows :certificate-secrets)))))))

(deftest permissions-and-expiration
  (let [owner (create-taxpayer!)]
    (activate! (submit! owner {:can-sign false}))
    (is (:ok (open-certificate! owner "mtls_adn")))
    (is (= {:error {:code :certificate-use-not-allowed}} (open-certificate! owner "sign_dps")))
    (is (thrown? clojure.lang.ExceptionInfo (open-certificate! owner "outra")))
    (is (= [["mtls_adn" "ok"]] (usage)))
    (query/run! *ds* {:update :certificates :set {:not-after [:- [:now] [:raw "interval '1 second'"]]}})
    (is (= {:error {:code :certificate-expired}} (open-certificate! owner "mtls_adn")))))

(deftest tampering-is-detected-and-recorded
  (let [a (create-taxpayer!)
        b (create-taxpayer!)
        ids (mapv (fn [owner] (doto (submit! owner {}) activate!)) [a b])]
    (testing "conteúdo de um certificado copiado para o registro de outro"
      (let [source (first (filter #(= (ids 0) (:certificate-id %)) (rows :certificate-secrets)))]
        (query/run! *ds* {:update :certificate-secrets
                          :set    (dissoc source :certificate-id)
                          :where  [:= :certificate-id (ids 1)]}))
      (is (thrown? java.security.GeneralSecurityException (open-certificate! b "sign_dps"))))
    (testing "outra chave mestra com o mesmo id"
      (is (thrown? java.security.GeneralSecurityException
                   (open-certificate! a "sign_dps" (custody-keys/keyring (:keks (custody-keys/generate "k1")))))))
    (testing "chave mestra ausente"
      (is (thrown-with-msg? Exception #"Chave mestra ausente"
                            (open-certificate! a "sign_dps" (custody-keys/keyring (:keks (custody-keys/generate "k2")))))))
    (is (= [["sign_dps" "error"] ["sign_dps" "error"] ["sign_dps" "error"]] (usage)))))

(deftest a-new-master-key-still-opens-old-certificates
  (let [owner (create-taxpayer!)]
    (activate! (submit! owner {}))
    (let [old     (secret/reveal (:keks (custody/worker-config)))
          new     (secret/reveal (:keks (custody-keys/generate "k2")))
          keyring (custody-keys/keyring (secret/secret (str new "," old)))]
      (is (:ok (open-certificate! owner "sign_dps" keyring))))))

(deftest no-audit-no-certificate
  (let [owner (create-taxpayer!)]
    (activate! (submit! owner {}))
    (testing "a auditoria não pode ser alterada"
      (open-certificate! owner "sign_dps")
      (doseq [statement [{:update :certificate-usage :set {:result "error"}}
                         {:delete-from :certificate-usage}]]
        (is (thrown-with-msg? Exception #"só aceita inserção" (query/run! *ds* statement)))))
    (query/run! *ds* {:raw "ALTER TABLE certificate_usage RENAME TO indisponivel"})
    (is (thrown? java.sql.SQLException (open-certificate! owner "sign_dps")))))
