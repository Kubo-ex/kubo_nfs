(ns kubo-nfse.modules.certificates.commands.activate-certificate
  (:require
   [clojure.data.json :as json]
   [clojure.string :as str]
   [kubo-nfse.integrations.vault.destroy :as vault-destroy]
   [kubo-nfse.integrations.vault.store :as vault-store]
   [kubo-nfse.modules.certificates.db.lock-taxpayer :refer [lock-taxpayer!]]
   [kubo-nfse.modules.certificates.db.revoke :refer [revoke!]]
   [kubo-nfse.modules.certificates.domain.problem :refer [problem]]
   [kubo-nfse.modules.certificates.domain.upload-context :as upload-context]
   [kubo-nfse.platform.crypto.pkcs12 :as pkcs12]
   [kubo-nfse.platform.crypto.sealed-box :as sealed-box]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.outbox.record :refer [record!]]
   [kubo-nfse.platform.secret :as secret]
   [next.jdbc :as jdbc])
  (:import
   (java.nio.charset StandardCharsets)
   (java.security GeneralSecurityException)
   (java.security.cert X509Certificate)
   (java.time Instant)
   (java.util Arrays Base64)))

(defn- find-pending [ds certificate-id]
  (first (query/run! ds {:select [:c.id :c.taxpayer-id :c.upload-enc :t.document :t.api-client-id]
                         :from   [[:certificates :c]]
                         :join   [[:taxpayers :t] [:= :t.id :c.taxpayer-id]]
                         :where  [:and [:= :c.id certificate-id] [:= :c.status "pending"]]})))

(defn- open-upload
  "{:pfx bytes :password String}, ou nil se o envio foi cifrado para outra chave."
  [private-key {:keys [id upload-enc]}]
  (try
    (let [bytes (sealed-box/open (secret/reveal private-key) (upload-context/build id) upload-enc)]
      (try
        (update (json/read-str (String. bytes StandardCharsets/UTF_8) :key-fn keyword)
                :pfx #(.decode (Base64/getDecoder) ^String %))
        (finally (Arrays/fill bytes (byte 0)))))
    (catch GeneralSecurityException _ nil)))

(defn- inspect
  "{:certificate X509Certificate} se o arquivo serve para o contribuinte, ou {:reason …}."
  [{:keys [document]} {:keys [pfx ^String password] :as upload}]
  (if-not upload
    {:reason :unreadable-upload}
    (let [{:keys [ok error]} (pkcs12/read-pfx pfx (.toCharArray password))
          certificate        (first (:chain ok))]
      (if-let [reason (or (:code error) (problem document certificate (Instant/now)))]
        {:reason reason}
        {:certificate certificate}))))

(defn- finish!
  "Grava o resultado, se o envio ainda estiver pendente: ele pode ter sido revogado ou substituído
  durante a conferência. Devolve se gravou."
  [tx {:keys [id]} changes]
  (boolean (seq (query/run! tx {:update    :certificates
                                :set       (assoc changes :upload-enc nil)
                                :where     [:and [:= :id id] [:= :status "pending"]]
                                :returning [:id]}))))

(defn- notify! [tx {:keys [id taxpayer-id api-client-id]} type details]
  (record! tx {:api-client-id api-client-id
               :type          type
               :payload       (merge {:certificate_id (str id) :taxpayer_id (str taxpayer-id)} details)}))

(defn- reason-code [reason]
  (str/replace (name reason) "-" "_"))

(defn- reject! [ds {:keys [taxpayer-id] :as pending} reason]
  (jdbc/with-transaction [tx ds]
    (lock-taxpayer! tx taxpayer-id)
    (when (finish! tx pending {:status "rejected" :rejection-reason (reason-code reason)})
      (notify! tx pending "certificate.rejected" {:reason (reason-code reason)}))))

(defn- activate! [ds keyring {:keys [id taxpayer-id] :as pending} upload ^X509Certificate certificate]
  (jdbc/with-transaction [tx ds]
    (lock-taxpayer! tx taxpayer-id)
    (let [previous  (revoke! tx [:and [:= :taxpayer-id taxpayer-id] [:= :status "active"]])
          not-after (.toInstant (.getNotAfter certificate))]
      (vault-destroy/destroy! tx previous)
      (if (finish! tx pending {:status        "active"
                               :subject       (.getName (.getSubjectX500Principal certificate))
                               :serial-number (.toString (.getSerialNumber certificate) 16)
                               :not-before    (.atOffset (.toInstant (.getNotBefore certificate))
                                                         java.time.ZoneOffset/UTC)
                               :not-after     (.atOffset not-after java.time.ZoneOffset/UTC)
                               :activated-at  [:now]})
        (do (vault-store/store! tx keyring
                                {:certificate-id id
                                 :pfx            (:pfx upload)
                                 :password       (.getBytes ^String (:password upload) StandardCharsets/UTF_8)})
            (notify! tx pending "certificate.activated" {:not_after (str not-after)}))
        ;; O envio deixou de valer: o certificado que estava ativo precisa continuar ativo.
        (.rollback tx)))))

(defn execute
  "Abre o envio, confere e guarda no cofre, no lugar do certificado anterior. Um motivo de recusa é
  um resultado normal, avisado ao cliente. Seguro se repetido: só age sobre envio pendente."
  [{:keys [ds keyring upload-private-key]} {:keys [certificate-id]}]
  (when-let [pending (find-pending ds certificate-id)]
    (let [upload                       (open-upload upload-private-key pending)
          {:keys [reason certificate]} (inspect pending upload)]
      (if reason
        (reject! ds pending reason)
        (activate! ds keyring pending upload certificate))
      (some-> ^bytes (:pfx upload) (Arrays/fill (byte 0)))))
  {:ok {:id certificate-id}})
