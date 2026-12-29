(ns kubo-nfse.modules.events.domain.event)

(defn build
  "Evento como o cliente o vê, igual no feed e no webhook. `payload` já vem decodificado."
  [{:keys [event-id type created-at payload]}]
  {:id         (str event-id)
   :type       type
   :created_at created-at
   :data       payload})
