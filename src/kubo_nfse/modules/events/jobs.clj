(ns kubo-nfse.modules.events.jobs
  (:require
   [kubo-nfse.modules.events.commands.deliver-event :as deliver-event]))

(defn handlers
  "Tipo de job → tratador. Rodam na fila `webhooks`, separada: um cliente que demora a responder não
  atrasa as emissões."
  [deps]
  {"deliver_event" (fn [{:keys [payload]}]
                     (deliver-event/execute deps {:event-id (parse-uuid (:event-id payload))}))})
