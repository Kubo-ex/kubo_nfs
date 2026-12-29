(ns kubo-nfse.modules.issuance.db.schedule
  (:require
   [kubo-nfse.platform.queue.enqueue :refer [enqueue!]]))

(defn schedule!
  "Agenda um passo da emissão (`sign_dps`, `submit_dps` ou `cancel_nfse`), sem repetir um que já esteja na fila."
  [connectable kind issuance-id]
  (enqueue! connectable {:kind       kind
                         :payload    {:issuance-id (str issuance-id)}
                         :unique-key (str kind ":" issuance-id)}))
