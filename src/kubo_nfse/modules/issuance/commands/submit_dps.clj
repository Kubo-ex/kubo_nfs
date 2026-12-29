(ns kubo-nfse.modules.issuance.commands.submit-dps
  "Envio da DPS assinada. Regra central: enquanto a nota puder existir, a emissão nunca vira falha
  nem é reenviada sem consultar a Sefin antes."
  (:require
   [kubo-nfse.integrations.archive.save :as archive]
   [kubo-nfse.integrations.sefin.fetch-nfse :refer [fetch-nfse]]
   [kubo-nfse.integrations.sefin.find-access-key :refer [find-access-key]]
   [kubo-nfse.integrations.sefin.submit-dps :refer [submit-dps!]]
   [kubo-nfse.integrations.vault.open :refer [open!]]
   [kubo-nfse.modules.issuance.db.change-status :refer [change-status!]]
   [kubo-nfse.modules.issuance.db.conclude :refer [conclude!]]
   [kubo-nfse.modules.issuance.db.find-issuance :refer [find-issuance]]
   [kubo-nfse.modules.issuance.db.link-document :refer [link-document!]]
   [kubo-nfse.modules.issuance.domain.nfse :as nfse]
   [kubo-nfse.modules.issuance.queries.get-document :as get-document]
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.xml.parse :refer [parse]]
   [next.jdbc :as jdbc]))

(def ^:private already-issued-code
  "A Sefin já tem uma nota para esta série e número."
  "E0014")

(defn- done [issuance]
  {:ok {:id (:id issuance)}})

(defn- save-nfse! [tx archive {:keys [id taxpayer-id environment]} nfse-xml]
  (link-document! tx id "nfse" (archive/save! tx archive {:taxpayer-id taxpayer-id
                                                          :environment environment
                                                          :xml         nfse-xml})))

(defn- authorize! [{:keys [ds archive issuance]} {:keys [access-key nfse-xml]}]
  (let [number (nfse/number (parse nfse-xml))]
    (conclude! ds issuance :authorized
               {:changes  {:access-key access-key :nfse-number number :authorized-at [:now]}
                :save-documents! #(save-nfse! % archive issuance nfse-xml)
                :details  {:access_key access-key :nfse_number number}})
    (done issuance)))

(defn- reject! [{:keys [ds issuance]} messages]
  (conclude! ds issuance :rejected {:changes {:rejection (jsonb/encode messages)}
                                    :details {:messages messages}})
  (done issuance))

(defn- fail! [{:keys [ds issuance]} reason]
  (conclude! ds issuance :failed {:changes {:failure-reason reason} :details {:reason reason}})
  (done issuance))

(defn- postpone!
  "Sem resposta segura: o erro devolvido faz a fila tentar de novo mais tarde."
  [{:keys [ds issuance]} code]
  (when (= "sent" (:status issuance))
    (jdbc/with-transaction [tx ds]
      (change-status! tx issuance :retrying {:detail {:reason (name code)}})))
  {:error {:code code}})

(defn- find-existing
  "Nota que a Sefin já tem para o identificador da DPS: {:ok nota-ou-nil} ou {:error …}."
  [{:keys [sefin sefin-input]}]
  (let [{access-key :ok :as found} (find-access-key sefin sefin-input)]
    (if-not access-key
      found
      (let [{:keys [ok error]} (fetch-nfse sefin (assoc sefin-input :access-key access-key))]
        (if error
          {:error error}
          {:ok {:access-key access-key :nfse-xml ok}})))))

(defn- settle-existing! [{:keys [sefin-input] :as context} {:keys [nfse-xml] :as note}]
  (if (nfse/issued-from? (parse (:dps-xml sefin-input)) (parse nfse-xml))
    (authorize! context note)
    (reject! context [{:code        "dps_number_taken"
                       :description "Outro sistema já emitiu uma nota com esta série e número. Use outra série."}])))

(defn- mark-sent!
  "Registra a intenção antes da chamada: se o worker cair, o próximo saberá que precisa consultar.
  Devolve o contexto atualizado, ou nil se outro job chegou antes."
  [{:keys [ds issuance] :as context}]
  (if (= "sent" (:status issuance))
    context
    (when (jdbc/with-transaction [tx ds]
            (change-status! tx issuance :sent {:changes {:attempts [:+ :attempts 1]}}))
      (assoc-in context [:issuance :status] "sent"))))

(defn- submit! [{:keys [sefin sefin-input first-time?] :as context}]
  (let [{:keys [ok error]}      (submit-dps! sefin sefin-input)
        {:keys [code messages]} error]
    (cond
      ok
      (authorize! context ok)

      (and (= :rejected code) (some #(= already-issued-code (:code %)) messages))
      (let [{note :ok} (find-existing context)]
        (if note
          (settle-existing! context note)
          (postpone! context :unknown-result)))

      (= :rejected code)
      (reject! context messages)

      (and (= :certificate-refused code) first-time?)
      (fail! context "certificate_refused")

      :else
      (postpone! context code))))

(defn- proceed! [{:keys [first-time?] :as context}]
  (let [{note :ok error :error} (if first-time? {:ok nil} (find-existing context))]
    (cond
      error (postpone! context (:code error))
      note  (settle-existing! context note)
      :else (if-let [context (mark-sent! context)]
              (submit! context)
              (done (:issuance context))))))

(defn- send! [{:keys [ds keyring issuance first-time?] :as context}]
  (let [{certificate :ok error :error} (open! ds keyring {:taxpayer-id (:taxpayer-id issuance)
                                                          :purpose     "mtls_sefin"
                                                          :reference   (:id issuance)})]
    (cond
      (nil? error) (proceed! (assoc-in context [:sefin-input :certificate] certificate))
      first-time?  (fail! context "certificate_unavailable")
      :else        (postpone! context (:code error)))))

(defn execute
  "Envia a DPS e grava o resultado. Em uma nova tentativa, consulta a Sefin antes de reenviar."
  [{:keys [ds] :as deps} {:keys [issuance-id]}]
  (if-let [{:keys [id api-client-id environment dps-id status] :as issuance}
           (find-issuance ds issuance-id ["signed" "sent" "retrying"])]
    (let [{dps-xml :ok error :error} (get-document/execute deps {:api-client-id api-client-id
                                                                 :issuance-id   id
                                                                 :kind          "dps"})
          context                    (assoc (select-keys deps [:ds :keyring :sefin :archive])
                                            :issuance    issuance
                                            :first-time? (= "signed" status)
                                            :sefin-input {:environment environment
                                                          :dps-id      dps-id
                                                          :dps-xml     dps-xml})]
      (if error
        (postpone! context (:code error))
        (send! context)))
    {:ok {:id issuance-id}}))
