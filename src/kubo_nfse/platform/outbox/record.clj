(ns kubo-nfse.platform.outbox.record
  (:require
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.queue.enqueue :refer [enqueue!]])
  (:import
   (java.sql Connection)))

(defn- in-transaction? [connectable]
  (and (instance? Connection connectable)
       (not (.getAutoCommit ^Connection connectable))))

(def ^:private delivery-attempts
  "Com a espera da fila (dobra até 1 hora), cobre cerca de 24 horas (ADR-0006)."
  32)

(defn record!
  "Registra um evento para o cliente de API e agenda a entrega ao webhook, na mesma transação da
  mudança de estado.
  Lança exceção fora de uma transação. Devolve o `event-id`.

  Chame como **último passo** da transação. O bloqueio por cliente faz os ids aparecerem em
  ordem: sem ele, um evento de id menor confirmado depois seria pulado por quem lê o feed."
  [tx {:keys [api-client-id type payload]}]
  (when-not (in-transaction? tx)
    (throw (IllegalStateException. "Eventos só podem ser registrados dentro de uma transação")))
  (query/run! tx {:select [[[:pg_advisory_xact_lock [:hashtextextended (str "outbox:" api-client-id) 0]]]]})
  (let [event-id (random-uuid)]
    (query/run! tx {:insert-into :outbox-events
                    :values      [{:event-id      event-id
                                   :api-client-id api-client-id
                                   :type          type
                                   :payload       (jsonb/encode payload)}]})
    (enqueue! tx {:queue        "webhooks"
                  :kind         "deliver_event"
                  :payload      {:event-id (str event-id)}
                  :max-attempts delivery-attempts})
    event-id))
