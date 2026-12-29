(ns kubo-nfse.modules.certificates.commands.submit-certificate
  (:require
   [clojure.data.json :as json]
   [kubo-nfse.modules.certificates.db.lock-taxpayer :refer [lock-taxpayer!]]
   [kubo-nfse.modules.certificates.db.revoke :refer [revoke!]]
   [kubo-nfse.modules.certificates.domain.upload-context :as upload-context]
   [kubo-nfse.modules.taxpayers.queries.get-taxpayer :as get-taxpayer]
   [kubo-nfse.platform.crypto.sealed-box :as sealed-box]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.queue.enqueue :refer [enqueue!]]
   [kubo-nfse.platform.validation :as validation]
   [next.jdbc :as jdbc])
  (:import
   (java.nio.charset StandardCharsets)
   (java.util Base64)))

(defn- base64? [value]
  (and (string? value)
       (<= 1 (count value) 100000)
       (try (some? (.decode (Base64/getDecoder) ^String value))
            (catch IllegalArgumentException _ false))))

(def ^:private Input
  [:and
   [:map {:closed true}
    [:pfx [:fn {:error/message "arquivo .pfx em base64, de até 75 KB"} base64?]]
    [:password [:fn {:error/message "texto de até 200 caracteres"}
                #(and (string? %) (<= (count %) 200))]]
    [:can-query [:boolean {:error/message "use true ou false"}]]
    [:can-sign [:boolean {:error/message "use true ou false"}]]]
   [:fn {:error/message "permita ao menos um uso" :error/path [:can-sign]}
    (some-fn :can-query :can-sign)]])

(defn- seal [public-key certificate-id certificate]
  (sealed-box/seal public-key
                   (upload-context/build certificate-id)
                   (.getBytes (json/write-str (select-keys certificate [:pfx :password]))
                              StandardCharsets/UTF_8)))

(defn execute
  "Recebe o certificado, cifra na hora com a chave pública do worker e agenda a conferência.
  Um envio novo substitui outro ainda não conferido; o certificado ativo continua valendo até lá."
  [{:keys [ds upload-public-key]} {:keys [api-client-id taxpayer-id certificate]}]
  (if-let [error (validation/error Input certificate)]
    {:error error}
    (let [{:keys [error]} (get-taxpayer/execute {:ds ds} {:api-client-id api-client-id
                                                          :taxpayer-id   taxpayer-id})]
      (if error
        {:error error}
        (let [id  (random-uuid)
              box (seal upload-public-key id certificate)]
          (jdbc/with-transaction [tx ds]
            (lock-taxpayer! tx taxpayer-id)
            (revoke! tx [:and [:= :taxpayer-id taxpayer-id] [:= :status "pending"]])
            (query/run! tx {:insert-into :certificates
                            :values      [{:id          id
                                           :taxpayer-id taxpayer-id
                                           :can-query   (:can-query certificate)
                                           :can-sign    (:can-sign certificate)
                                           :upload-enc  box}]})
            (enqueue! tx {:kind "activate_certificate" :payload {:certificate-id (str id)}}))
          {:ok {:id id :status "pending"}})))))
