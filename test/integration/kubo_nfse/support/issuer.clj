(ns kubo-nfse.support.issuer
  "Contribuinte com certificado ativo, e uma Sefin falsa que guarda as notas que emitiu."
  (:require
   [clojure.data.json :as json]
   [clojure.string :as str]
   [kubo-nfse.integrations.sefin.payload :as payload]
   [kubo-nfse.modules.api-clients.commands.register-client :as register-client]
   [kubo-nfse.modules.certificates.commands.activate-certificate :as activate-certificate]
   [kubo-nfse.modules.certificates.commands.submit-certificate :as submit-certificate]
   [kubo-nfse.modules.taxpayers.commands.register-taxpayer :as register-taxpayer]
   [kubo-nfse.support.custody :as custody]
   [kubo-nfse.support.fake-sefin :as fake-sefin]
   [kubo-nfse.support.pfx :as pfx])
  (:import
   (java.util Base64)))

(def cnpj "12ABC34501DE35")

(defn create!
  "{:api-client-id :api-key :taxpayer-id :certificate-id}."
  [ds]
  (let [deps        (custody/deps ds)
        client      (:ok (register-client/execute deps {:name "Teste"}))
        owner       {:api-client-id (:id client)
                     :taxpayer-id   (get-in (register-taxpayer/execute
                                             deps {:api-client-id (:id client)
                                                   :taxpayer      {:document          cnpj
                                                                   :legal-name        "Empresa Fictícia"
                                                                   :municipality-code "3550308"
                                                                   :simples-nacional  "not_opted"}})
                                            [:ok :id])}
        certificate (get-in (submit-certificate/execute
                             deps (assoc owner :certificate
                                         {:pfx       (.encodeToString (Base64/getEncoder) (pfx/create {:cnpj cnpj}))
                                          :password  pfx/password
                                          :can-query true
                                          :can-sign  true}))
                            [:ok :id])]
    (activate-certificate/execute deps {:certificate-id certificate})
    (assoc owner :api-key (:api-key client) :certificate-id certificate)))

(defn note
  "NFS-e fictícia gerada a partir da DPS."
  [dps-xml]
  (let [dps    (str/replace-first (String. ^bytes dps-xml "UTF-8") #"^<\?xml[^>]*\?>" "")
        dps-id (second (re-find #"Id=\"(DPS[^\"]+)\"" dps))]
    {:dps-id     dps-id
     :access-key ;; município, ambiente, tipo e documento, série e número: 50 posições, no padrão do XSD
     (str (subs dps-id 3 10) "2" (subs dps-id 10 25) (subs dps-id 25) "0000000")
     :xml        (.getBytes (str "<NFSe xmlns=\"http://www.sped.fazenda.gov.br/nfse\"><infNFSe><nNFSe>77</nNFSe>"
                                 dps "</infNFSe></NFSe>") "UTF-8")}))

(defn- body [{:keys [dps-id access-key xml]}]
  (json/write-str {:tipoAmbiente 2 :idDps dps-id :chaveAcesso access-key :nfseXmlGZipB64 (payload/encode xml)}))

(defn refusal [code]
  {:status 400 :body (json/write-str {:erros [{:codigo code :descricao "Motivo"}]})})

(defn event
  "Evento de cancelamento fictício, com o pedido dentro."
  [request-xml]
  (.getBytes (str "<evento>" (str/replace-first (String. ^bytes request-xml "UTF-8") #"^<\?xml[^>]*\?>" "") "</evento>") "UTF-8"))

(defn- event-body [xml]
  (json/write-str {:tipoAmbiente 2 :eventoXmlGZipB64 (payload/encode xml)}))

(defn- respond-event [notes {:keys [method path] request-body :body}]
  (let [access-key (nth (str/split path #"/") 3)
        dps-id     (some (fn [[k v]] (when (= access-key (:access-key v)) k)) @notes)
        existing   (get-in @notes [dps-id :event])]
    (cond
      (= "GET" method) (if existing
                         {:status 200 :body (event-body existing)}
                         {:status 404 :body "{\"erro\":{\"codigo\":\"E404\"}}"})
      existing         {:status 400 :body "{\"erro\":{\"codigo\":\"E0840\",\"descricao\":\"Evento já vinculado\"}}"}
      :else            (let [xml (event (payload/decode (get (json/read-str request-body) "pedidoRegistroEventoXmlGZipB64")))]
                         (swap! notes assoc-in [dps-id :event] xml)
                         {:status 201 :body (event-body xml)}))))

(defn- respond [notes {:keys [method path] request-body :body :as request}]
  (let [id    (last (str/split path #"/"))
        found (fn [k] (first (filter #(= id (k %)) (vals @notes))))
        lookup (fn [k] (if-let [existing (found k)]
                         {:status 200 :body (body existing)}
                         {:status 404 :body "{\"erro\":{\"codigo\":\"E404\"}}"}))]
    (cond
      (str/includes? path "/eventos") (respond-event notes request)
      (= "POST" method)              (let [{:keys [dps-id] :as new-note}
                                           (note (payload/decode (get (json/read-str request-body) "dpsXmlGZipB64")))]
                                       (if (@notes dps-id)
                                         (refusal "E0014")
                                         (do (swap! notes assoc dps-id new-note)
                                             {:status 201 :body (body new-note)})))
      (str/includes? path "/dps/")   (lookup :dps-id)
      (str/includes? path "/nfse/")  (lookup :access-key))))

(defn with-sefin
  "Chama `(f {:deps :notes :requests :override})`. `override` é um atom com uma função
  (requisição, resposta normal) → resposta, para simular falhas."
  [ds f]
  (let [notes    (atom {})
        override (atom (fn [_ respond!] (respond!)))]
    (fake-sefin/with-server :after-request
      (fn [request] (@override request #(respond notes request)))
      (fn [endpoints requests]
        (f {:deps     (assoc (custody/deps ds) :sefin (assoc endpoints :timeout-ms 3000))
            :notes    notes
            :requests requests
            :override override})))))
