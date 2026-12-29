(ns kubo-nfse.modules.issuance.commands.cancel-nfse
  "Registro do cancelamento na Sefin. Diferente da emissão, reenviar é inofensivo: uma nota não é
  cancelada duas vezes. Por isso só consulta quando a Sefin recusa, para saber se ela já estava
  cancelada."
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.integrations.archive.save :as archive]
   [kubo-nfse.integrations.sefin.find-event :refer [find-event]]
   [kubo-nfse.integrations.sefin.register-event :refer [register-event!]]
   [kubo-nfse.integrations.vault.open :refer [open!]]
   [kubo-nfse.modules.issuance.db.change-status :refer [change-status!]]
   [kubo-nfse.modules.issuance.db.link-document :refer [link-document!]]
   [kubo-nfse.modules.issuance.db.notify :refer [notify!]]
   [kubo-nfse.modules.issuance.domain.build-cancellation :refer [build-cancellation event-code]]
   [kubo-nfse.modules.issuance.domain.layout :as layout]
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.xml.document :as document]
   [kubo-nfse.platform.xml.schema-errors :refer [schema-errors]]
   [kubo-nfse.platform.xml.serialize :refer [serialize]]
   [kubo-nfse.platform.xml.sign :refer [sign]]
   [next.jdbc :as jdbc]))

(defn- find-requested [ds issuance-id]
  (some-> (first (query/run! ds {:select [:i.id :i.api-client-id :i.taxpayer-id :i.environment :i.status :i.taxpayer
                                          :i.access-key [:c.id :cancellation-id] :c.reason :c.description
                                          :c.attempts :c.requested-at]
                                 :from   [[:issuances :i]]
                                 :join   [[:cancellations :c] [:and
                                                               [:= :c.issuance-id :i.id]
                                                               [:= :c.status "requested"]]]
                                 :where  [:and [:= :i.id issuance-id] [:= :i.status "cancel-requested"]]}))
          (update :taxpayer jsonb/decode)))

(defn- build [{:keys [taxpayer requested-at] :as issuance}]
  (document/build layout/namespace-uri
                  (build-cancellation (assoc issuance
                                             :document     (:document taxpayer)
                                             :requested-at (layout/local-time requested-at)))))

(defn- finish!
  "Conclui o pedido e avisa o cliente. Se outro job concluiu antes, não faz nada."
  [{:keys [ds archive]} {:keys [id cancellation-id taxpayer-id environment] :as issuance} to {:keys [changes event-xml type details]}]
  (jdbc/with-transaction [tx ds]
    (when (change-status! tx issuance to {:detail details})
      (query/run! tx {:update :cancellations
                      :set    (assoc changes :finished-at [:now])
                      :where  [:= :id cancellation-id]})
      (when event-xml
        (link-document! tx id "cancellation" (archive/save! tx archive {:taxpayer-id taxpayer-id
                                                                        :environment environment
                                                                        :xml         event-xml})))
      (notify! tx issuance type details)))
  {:ok {:id id}})

(defn- cancel! [deps {:keys [access-key] :as issuance} event-xml]
  (finish! deps issuance :canceled {:changes   {:status "registered"}
                                    :event-xml event-xml
                                    :type      "issuance.canceled"
                                    :details   {:access_key access-key}}))

(defn- reject! [deps issuance messages]
  (finish! deps issuance :authorized {:changes {:status "rejected" :rejection (jsonb/encode messages)}
                                      :type    "issuance.cancellation_rejected"
                                      :details {:messages messages}}))

(defn- fail! [deps issuance reason]
  (finish! deps issuance :authorized {:changes {:status "failed" :failure-reason reason}
                                      :type    "issuance.cancellation_failed"
                                      :details {:reason reason}}))

(defn- open-certificate [ds keyring {:keys [id taxpayer-id]} purpose]
  (open! ds keyring {:taxpayer-id taxpayer-id :purpose purpose :reference id}))

(defn- count-attempt! [ds {:keys [cancellation-id]}]
  (query/run! ds {:update :cancellations
                  :set    {:attempts [:+ :attempts 1]}
                  :where  [:= :id cancellation-id]}))

(defn- register! [{:keys [ds sefin] :as deps} {:keys [environment access-key attempts] :as issuance} certificate event-xml]
  (count-attempt! ds issuance)
  (let [input                   {:environment environment
                                 :certificate certificate
                                 :access-key  access-key
                                 :event-code  event-code
                                 :event-xml   event-xml}
        {:keys [ok error]}      (register-event! sefin input)
        {:keys [code messages]} error
        existing                (when (= :rejected code) (find-event sefin input))]
    (cond
      ok                                                (cancel! deps issuance ok)
      (:ok existing)                                    (cancel! deps issuance (:ok existing))
      (:error existing)                                 existing
      (= :rejected code)                                (reject! deps issuance messages)
      (and (= :certificate-refused code) (zero? attempts)) (fail! deps issuance "certificate_refused")
      :else                                             {:error {:code code}})))

(defn execute
  "Assina e envia o cancelamento pedido. Sem resposta segura, o erro faz a fila tentar de novo; a
  emissão só volta a `authorized` quando é certo que a nota não foi cancelada."
  [{:keys [ds keyring] :as deps} {:keys [issuance-id]}]
  (if-let [{:keys [attempts] :as issuance} (find-requested ds issuance-id)]
    (let [event   (build issuance)
          errors  (schema-errors "xsd/1.02/pedRegEvento_v1.02.xsd" event)
          signing (when-not (seq errors) (open-certificate ds keyring issuance "sign_event"))
          mtls    (when (:ok signing) (open-certificate ds keyring issuance "mtls_sefin"))
          error   (or (:error signing) (:error mtls))]
      (cond
        (seq errors)
        (do (log/error "Cancelamento fora do XSD na emissão" (str issuance-id) "com" (count errors) "erros")
            (fail! deps issuance "invalid_event"))

        (and error (zero? attempts)) (fail! deps issuance "certificate_unavailable")
        error                        {:error error}
        :else                        (register! deps issuance (:ok mtls) (sign (serialize event) (:ok signing)))))
    {:ok {:id issuance-id}}))
