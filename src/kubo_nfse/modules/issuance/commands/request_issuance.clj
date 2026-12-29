(ns kubo-nfse.modules.issuance.commands.request-issuance
  (:require
   [kubo-nfse.modules.certificates.queries.check-signing :as check-signing]
   [kubo-nfse.modules.issuance.db.schedule :refer [schedule!]]
   [kubo-nfse.modules.issuance.domain.dps-id :as dps-id]
   [kubo-nfse.modules.issuance.domain.fiscal-problems :refer [fiscal-problems]]
   [kubo-nfse.modules.issuance.domain.request :as request]
   [kubo-nfse.modules.issuance.queries.get-issuance :as get-issuance]
   [kubo-nfse.modules.taxpayers.queries.get-taxpayer :as get-taxpayer]
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.validation :as validation]
   [next.jdbc :as jdbc]))

(def ^:private default-series 1)

(defn- input-problem [{:keys [idempotency-key request]}]
  (if (and (string? idempotency-key) (re-matches #"[\x21-\x7e]{1,200}" idempotency-key))
    (validation/error request/Schema request)
    {:code :invalid-idempotency-key}))

(defn- find-previous
  "Pedido anterior com a mesma chave: {:id :same?}."
  [ds {:keys [api-client-id environment idempotency-key taxpayer-id request]}]
  (first (query/run! ds {:select [:id [[:and
                                        [:= :taxpayer-id taxpayer-id]
                                        [:= :input (jsonb/encode request)]] :same]]
                         :from   [:issuances]
                         :where  [:and
                                  [:= :api-client-id api-client-id]
                                  [:= :environment environment]
                                  [:= :idempotency-key idempotency-key]]})))

(defn- check
  "{:ok contribuinte} se a emissão pode ser aceita agora."
  [deps {:keys [taxpayer-id request] :as input}]
  (let [{taxpayer :ok :as found} (get-taxpayer/execute deps input)
        problems                 (when taxpayer (fiscal-problems taxpayer request))
        signing                  (when taxpayer (check-signing/execute deps {:taxpayer-id taxpayer-id}))]
    (cond
      (:error found)   found
      problems         {:error {:code :invalid-input :details problems}}
      (:error signing) signing
      :else            found)))

(defn- lock-key!
  "Dois pedidos simultâneos com a mesma chave: o segundo espera e encontra o primeiro."
  [tx {:keys [api-client-id environment idempotency-key]}]
  (query/run! tx {:select [[[:pg_advisory_xact_lock
                             [:hashtextextended (str "issuance:" api-client-id ":" environment ":" idempotency-key)
                              0]]]]}))

(defn- next-number! [tx environment document series]
  (-> (query/run! tx {:insert-into   :dps-counters
                      :values        [{:environment environment :document document :series series :last-number 1}]
                      :on-conflict   [:environment :document :series]
                      :do-update-set {:last-number [:+ :dps-counters.last-number 1]}
                      :returning     [:last-number]})
      first
      :last-number))

(defn- insert! [tx {:keys [api-client-id taxpayer-id environment idempotency-key request]} taxpayer]
  (let [id     (random-uuid)
        series (:series request default-series)
        number (next-number! tx environment (:document taxpayer) series)]
    (query/run! tx {:insert-into :issuances
                    :values      [{:id              id
                                   :api-client-id   api-client-id
                                   :taxpayer-id     taxpayer-id
                                   :environment     environment
                                   :idempotency-key idempotency-key
                                   :status          "received"
                                   :input           (jsonb/encode request)
                                   :taxpayer        (jsonb/encode (dissoc taxpayer :id :created-at))
                                   :dps-id          (dps-id/build taxpayer {:series series :number number})
                                   :series          series
                                   :number          number
                                   :issued-at       [:date_trunc "second" [:now]]}]})
    (query/run! tx {:insert-into :issuance-events
                    :values      [{:issuance-id id :to-status "received"}]})
    (schedule! tx "sign_dps" id)
    {:id id :same true}))

(defn- answer [deps {:keys [api-client-id]} {:keys [id same]}]
  (if same
    (get-issuance/execute deps {:api-client-id api-client-id :issuance-id id})
    {:error {:code :idempotency-key-reused}}))

(defn execute
  "Aceita um pedido de emissão, reserva o número da DPS e agenda a assinatura. Repetir o mesmo pedido
  com a mesma `idempotency-key` devolve a emissão já criada.

  `input`: {:api-client-id :environment :idempotency-key :taxpayer-id :request}."
  [{:keys [ds] :as deps} input]
  (if-let [problem (input-problem input)]
    {:error problem}
    (if-let [previous (find-previous ds input)]
      (answer deps input previous)
      (let [{taxpayer :ok error :error} (check deps input)]
        (if error
          {:error error}
          (answer deps input (jdbc/with-transaction [tx ds]
                               (lock-key! tx input)
                               (or (find-previous tx input)
                                   (insert! tx input taxpayer)))))))))
