(ns kubo-nfse.integrations.sefin.submit-dps
  (:require
   [kubo-nfse.integrations.sefin.messages :refer [messages]]
   [kubo-nfse.integrations.sefin.payload :as payload]
   [kubo-nfse.integrations.sefin.request :refer [request!]]))

(def ^:private environment-codes {"production" 1, "homologation" 2})

(defn- issued
  "A nota gerada, ou nil se a resposta não for claramente a da DPS enviada."
  [{:keys [environment dps-id]} body]
  (let [nfse-xml   (payload/decode (:nfsexmlgzipb64 body))
        access-key (:chaveacesso body)]
    (when (and nfse-xml
               (string? access-key)
               (re-matches #"[0-9A-Z]{50}" access-key)
               (= dps-id (:iddps body))
               (= (environment-codes environment) (:tipoambiente body)))
      {:access-key access-key
       :nfse-xml   nfse-xml
       :alerts     (messages body :alertas)})))

(defn submit-dps!
  "Envia a DPS assinada. Devolve {:ok {:access-key :nfse-xml :alerts}} ou {:error {:code …}}:

  :rejected             a Sefin recusou, com os motivos em :messages; nenhuma nota desta tentativa
  :certificate-refused  o certificado não foi aceito; nenhuma nota
  :unknown-result       a nota pode existir: consulte pela DPS (`find-access-key`) antes de reenviar

  `submission`: {:environment :certificate :dps-id :dps-xml}."
  [endpoints {:keys [environment certificate dps-xml] :as submission}]
  (let [{:keys [status body]} (request! endpoints {:environment environment
                                                   :certificate certificate
                                                   :method      "POST"
                                                   :path        "/nfse"
                                                   :body        {:dpsXmlGZipB64 (payload/encode dps-xml)}})
        reasons (messages body :erros :erro)
        note    (when (= 201 status) (issued submission body))]
    (cond
      note                                    {:ok note}
      (and (= 400 status) (seq reasons))      {:error {:code :rejected :messages reasons}}
      (contains? #{401 403} status)           {:error {:code :certificate-refused :messages reasons}}
      :else                                   {:error {:code :unknown-result}})))
