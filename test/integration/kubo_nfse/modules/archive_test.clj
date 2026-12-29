(ns kubo-nfse.modules.archive-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing use-fixtures]]
   [kubo-nfse.integrations.archive.open :refer [open]]
   [kubo-nfse.integrations.archive.save :refer [save!]]
   [kubo-nfse.modules.archive.commands.resume-uploads :as resume-uploads]
   [kubo-nfse.modules.archive.commands.upload-xml :as upload-xml]
   [kubo-nfse.modules.archive.commands.verify-xmls :as verify-xmls]
   [kubo-nfse.platform.crypto.custody-keys :as custody-keys]
   [kubo-nfse.platform.crypto.sha256 :as sha256]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.secret :as secret]
   [kubo-nfse.support.custody :as custody]
   [kubo-nfse.support.database :as database :refer [*ds*]]
   [kubo-nfse.support.fake-r2 :refer [with-r2]]
   [kubo-nfse.support.issuer :as issuer]
   [next.jdbc :as jdbc])
  (:import
   (java.security GeneralSecurityException)))

(use-fixtures :each database/with-migrated-database)

(def ^:private xml (.getBytes "<NFSe>São Paulo 12ABC34501DE35</NFSe>" "UTF-8"))

(defn- with-archive
  "`(f {:deps :save! :objects …})`, com um contribuinte cadastrado."
  [f]
  (with-r2
    (fn [{:keys [store] :as r2}]
      (let [deps  (assoc-in (custody/deps *ds*) [:archive :store] store)
            owner (issuer/create! *ds*)]
        (f (assoc r2
                  :deps deps
                  :save! #(jdbc/with-transaction [tx *ds*]
                            (save! tx (:archive deps) (merge {:taxpayer-id (:taxpayer-id owner)
                                                              :environment "homologation"
                                                              :xml         xml}
                                                             %)))))))))

(defn- row [id]
  (first (query/run! *ds* {:select [:*] :from :archived-xmls :where [:= :id id]})))

(defn- upload! [deps id]
  (upload-xml/execute deps {:xml-id id}))

(defn- text [deps id]
  (some-> (:ok (open *ds* (:archive deps) id)) (String. "UTF-8")))

(defn- readable? [^bytes content]
  (str/includes? (String. content "ISO-8859-1") "12ABC34501DE35"))

(deftest from-the-database-to-r2
  (with-archive
    (fn [{:keys [deps save! objects]}]
      (let [id (save! {})]
        (is (= [(sha256/hex xml) (count xml) nil] ((juxt :xml-hash :size-bytes :archived-at) (row id))))
        (is (not (readable? (:content (row id)))) "cifrado também no banco")
        (is (= (String. ^bytes xml "UTF-8") (text deps id)))
        (is (= {:ok {:id id}} (upload! deps id)))
        (is (= [nil true] ((juxt :content (comp some? :archived-at)) (row id))) "a cópia do banco sai")
        (is (= 1 (count @objects)))
        (is (not-any? readable? (vals @objects)))
        (is (= (String. ^bytes xml "UTF-8") (text deps id)) "agora vem do R2")
        (testing "repetir não faz nada"
          (is (= {:ok {:id id}} (upload! deps id)))
          (is (= 1 (count @objects))))
        (testing "o mesmo XML guardado de novo também abre"
          (let [other (save! {})]
            (upload! deps other)
            (is (= 2 (count @objects)))
            (is (= (text deps id) (text deps other)))))))))

(deftest saved-only-with-the-result
  (with-archive
    (fn [{:keys [deps]}]
      (is (thrown? Exception (jdbc/with-transaction [tx *ds*]
                               (save! tx (:archive deps) {:taxpayer-id (:id (first (query/run! *ds* {:select [:id] :from :taxpayers})))
                                                          :environment "homologation" :xml xml})
                               (throw (Exception. "desfaz")))))
      (is (= [] (query/run! *ds* {:select [:id] :from :archived-xmls}))))))

(deftest nothing-is-lost-when-r2-fails
  (with-archive
    (fn [{:keys [deps save! override objects]}]
      (let [id     (save! {})
            normal @override]
        (doseq [broken [(constantly {:status 500})
                        (fn [{:keys [method]} respond!] (if (= "GET" method) {:status 500} (respond!)))
                        (fn [{:keys [method]} respond!] (if (= "GET" method) {:status 200 :body (.getBytes "x")} (respond!)))]]
          (reset! override broken)
          (is (:error (upload! deps id)))
          (is (some? (:content (row id))) "a cópia do banco fica")
          (is (= (String. ^bytes xml "UTF-8") (text deps id)) "e continua disponível"))
        (reset! override normal)
        (is (:ok (upload! deps id)))
        (is (= 1 (count @objects)))))))

(deftest tampering-is-detected
  (with-archive
    (fn [{:keys [deps save! objects]}]
      (let [[a b] (repeatedly 2 #(save! {}))]
        (run! #(upload! deps %) [a b])
        (testing "chaves de um registro não servem em outro"
          (query/run! *ds* {:update :archived-xmls :set {:dek-enc (:dek-enc (row b))} :where [:= :id a]})
          (is (thrown? GeneralSecurityException (text deps a))))
        (testing "outra chave mestra"
          (is (thrown? GeneralSecurityException
                       (text (assoc-in deps [:archive :keyring]
                                       (custody-keys/keyring "XML_KEKS" (custody-keys/generate-keks "k1"))) b))))
        (testing "objeto alterado ou apagado no R2"
          (swap! objects update-vals (fn [^bytes content] (doto (aclone content) (aset 20 (byte (bit-xor 1 (aget content 20)))))))
          (is (= {:error {:code :object-corrupted}} (open *ds* (:archive deps) b)))
          (reset! objects {})
          (is (= {:error {:code :object-missing}} (open *ds* (:archive deps) b))))))))

(deftest content-of-another-record-does-not-open
  (with-archive
    (fn [{:keys [deps save!]}]
      (let [a (save! {})
            b (save! {:xml (.getBytes "<outra/>")})]
        (query/run! *ds* {:update :archived-xmls
                          :set    (select-keys (row b) [:xml-hash :size-bytes :dek-enc :content])
                          :where  [:= :id a]})
        (is (= "<outra/>" (text deps b)))
        (is (thrown? GeneralSecurityException (text deps a)) "nem com todos os dados copiados")))))

(deftest master-key-rotation
  (with-archive
    (fn [{:keys [deps] :as context}]
      (let [old ((:save! context) {})
            both (custody-keys/keyring "XML_KEKS" (secret/secret (str (secret/reveal (custody-keys/generate-keks "k2")) ","
                                                                      (secret/reveal (:keks (custody/archive-config))))))
            deps (assoc-in deps [:archive :keyring] both)
            new  (jdbc/with-transaction [tx *ds*]
                   (save! tx (:archive deps) {:taxpayer-id (:taxpayer-id (row old)) :environment "production" :xml xml}))]
        (is (= ["k1" "k2"] (map (comp :key-id row) [old new])))
        (is (= (text deps old) (text deps new)))))))

(deftest resume-abandoned-uploads
  (with-archive
    (fn [{:keys [deps save!]}]
      (let [stuck   (save! {})
            waiting (save! {:delay-ms 60000})
            done    (save! {})
            resume  #(get-in (resume-uploads/execute deps {}) [:ok :resumed])]
        (upload! deps done)
        (is (= [] (resume)) "ainda têm job")
        (query/run! *ds* {:update :jobs :set {:state "dead"} :where [:<> :unique-key (str "archive_xml:" waiting)]})
        (is (= [stuck] (resume)))
        (is (= [] (resume)))))))

(deftest verification
  (with-archive
    (fn [{:keys [deps save! objects override]}]
      (let [[a b c] (repeatedly 3 #(save! {}))
            verify  #(get-in (verify-xmls/execute deps {:limit %}) [:ok :damaged])
            old!    #(query/run! *ds* {:update :archived-xmls :set {:verified-at [:- [:now] [:raw "interval '30 days'"]]}
                                       :where [:<> :archived-at nil]})
            recent  #(count (query/run! *ds* {:select [:id] :from :archived-xmls
                                              :where [:> :verified-at [:- [:now] [:raw "interval '1 day'"]]]}))]
        (run! #(upload! deps %) [a b])
        (old!)
        (is (= [] (verify 1)))
        (is (= 1 (recent)))
        (is (= [] (verify 1)) "o seguinte é o mais antigo")
        (is (= 2 (recent)))
        (is (nil? (:verified-at (row c))) "só confere o que está no R2")
        (swap! objects dissoc (first (filter #(str/includes? % (:object-hash (row a))) (keys @objects))))
        (query/run! *ds* {:update :archived-xmls :set {:dek-enc (:dek-enc (row a))} :where [:= :id b]})
        (old!)
        (is (= #{a b} (set (verify 10))) "apagado e com a chave trocada")
        (is (= #{a b} (set (verify 10))) "continua avisando")
        (reset! override (constantly {:status 503}))
        (is (= [] (verify 10)) "R2 fora do ar não é dano")))))
