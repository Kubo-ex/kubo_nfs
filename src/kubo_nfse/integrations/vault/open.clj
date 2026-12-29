(ns kubo-nfse.integrations.vault.open
  (:require
   [kubo-nfse.integrations.vault.context :as context]
   [kubo-nfse.platform.crypto.aes-gcm :as aes-gcm]
   [kubo-nfse.platform.crypto.pkcs12 :as pkcs12]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.nio ByteBuffer)
   (java.nio.charset StandardCharsets)
   (java.util Arrays)))

(def ^:private permissions
  "Finalidade → permissão que o cliente de API precisa ter dado."
  {"sign_dps" :can-sign, "sign_event" :can-sign, "mtls_sefin" :can-sign, "mtls_adn" :can-query})

(defn- find-active [ds taxpayer-id]
  (first (query/run! ds {:select [:c.id :c.can-sign :c.can-query [[:<= :c.not-after [:now]] :expired]
                                  :s.key-id :s.dek-enc :s.pfx-enc :s.password-enc]
                         :from   [[:certificates :c]]
                         :join   [[:certificate-secrets :s] [:= :s.certificate-id :c.id]]
                         :where  [:and [:= :c.taxpayer-id taxpayer-id] [:= :c.status "active"]]})))

(defn- decode-password ^chars [^bytes password]
  (let [buffer (.decode StandardCharsets/UTF_8 (ByteBuffer/wrap password))
        chars  (char-array (.remaining buffer))]
    (.get buffer chars)
    (Arrays/fill (.array buffer) \space)
    chars))

(defn- decrypt [keyring {:keys [id key-id dek-enc pfx-enc password-enc]}]
  (let [kek     (or (get-in (secret/reveal keyring) [:keys key-id])
                    (throw (ex-info "Chave mestra ausente em CERTIFICATE_KEKS" {:key-id key-id})))
        dek     (aes-gcm/decrypt kek (context/build id key-id "dek") dek-enc)
        pfx     (aes-gcm/decrypt dek (context/build id key-id "pfx") pfx-enc)
        bytes   (aes-gcm/decrypt dek (context/build id key-id "password") password-enc)
        chars   (decode-password bytes)
        {:keys [ok error]} (pkcs12/read-pfx pfx chars)]
    (run! #(Arrays/fill ^bytes % (byte 0)) [dek pfx bytes])
    (Arrays/fill chars \space)
    (or ok (throw (ex-info "Certificado guardado não abriu" {:code (:code error)})))))

(defn- record-usage! [ds certificate-id {:keys [purpose reference]} result]
  (query/run! ds {:insert-into :certificate-usage
                  :values      [{:certificate-id certificate-id
                                 :purpose        purpose
                                 :reference      (some-> reference str)
                                 :result         result}]}))

(defn open!
  "Única forma de obter um certificado em claro. Só entrega depois de gravar o uso na auditoria:
  sem registro, sem certificado. Não guarde o resultado além da operação.

  `:purpose`: sign_dps, sign_event, mtls_sefin ou mtls_adn. Devolve
  {:ok {:private-key Secret :chain […]}} ou {:error {:code …}}."
  [ds keyring {:keys [taxpayer-id purpose] :as request}]
  (let [permission  (or (permissions purpose)
                        (throw (ex-info "Finalidade desconhecida" {:purpose purpose})))
        certificate (find-active ds taxpayer-id)]
    (cond
      (nil? certificate)             {:error {:code :no-active-certificate}}
      (:expired certificate)         {:error {:code :certificate-expired}}
      (not (permission certificate)) {:error {:code :certificate-use-not-allowed}}
      :else
      (let [opened (try
                     (decrypt keyring certificate)
                     (catch Exception e
                       (record-usage! ds (:id certificate) request "error")
                       (throw e)))]
        (record-usage! ds (:id certificate) request "ok")
        {:ok opened}))))
