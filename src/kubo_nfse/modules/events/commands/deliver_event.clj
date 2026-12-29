(ns kubo-nfse.modules.events.commands.deliver-event
  (:require
   [clojure.data.json :as json]
   [clojure.string :as str]
   [kubo-nfse.integrations.webhook.send :refer [send!]]
   [kubo-nfse.modules.events.domain.event :as event]
   [kubo-nfse.modules.events.domain.secret-context :as secret-context]
   [kubo-nfse.modules.events.domain.signature :as signature]
   [kubo-nfse.platform.crypto.sealed-box :as sealed-box]
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.nio.charset StandardCharsets)
   (java.time Instant)))

(defn- find-pending
  "Evento ainda não entregue de um cliente ativo que tem webhook."
  [ds event-id]
  (some-> (first (query/run! ds {:select [:e.event-id :e.type :e.payload :e.created-at :e.api-client-id
                                          :w.url :w.secret-enc]
                                 :from   [[:outbox-events :e]]
                                 :join   [[:api-clients :c] [:= :c.id :e.api-client-id]
                                          [:webhooks :w] [:= :w.api-client-id :e.api-client-id]]
                                 :where  [:and
                                          [:= :e.event-id event-id]
                                          [:= :e.delivered-at nil]
                                          [:= :c.disabled-at nil]]}))
          (update :payload jsonb/decode)))

(defn- open-secret [upload-private-key {:keys [api-client-id secret-enc]}]
  (String. (sealed-box/open (secret/reveal upload-private-key) (secret-context/build api-client-id) secret-enc)
           StandardCharsets/UTF_8))

(defn- build-request [upload-private-key {:keys [event-id url] :as pending}]
  (let [timestamp (str (.getEpochSecond (Instant/now)))
        body      (json/write-str (event/build pending) :escape-unicode false)]
    {:url     url
     :body    body
     :headers {"Kubo-Event-Id"  (str event-id)
               "Kubo-Timestamp" timestamp
               "Kubo-Signature" (signature/sign (open-secret upload-private-key pending) timestamp body)}}))

(defn- save-result! [ds {:keys [api-client-id event-id]} failure]
  (when-not failure
    (query/run! ds {:update :outbox-events
                    :set    {:delivered-at [:now]}
                    :where  [:= :event-id event-id]}))
  (query/run! ds {:update :webhooks
                  :set    (if failure
                            {:last-failed-at [:now] :last-failure failure}
                            {:last-delivered-at [:now]})
                  :where  [:= :api-client-id api-client-id]}))

(defn execute
  "Entrega um evento ao webhook. Sem webhook, ou já entregue, não faz nada. Pode entregar duas vezes
  se o worker cair antes de gravar o resultado: o cliente ignora repetidos pelo `Kubo-Event-Id`."
  [{:keys [ds upload-private-key private-network-allowed?]} {:keys [event-id]}]
  (let [pending         (find-pending ds event-id)
        {:keys [error]} (when pending
                          (send! {:private-network-allowed? private-network-allowed?}
                                 (build-request upload-private-key pending)))]
    (when pending
      (save-result! ds pending (some-> (:code error) name (str/replace "-" "_"))))
    (if error
      {:error error}
      {:ok {:id event-id}})))
