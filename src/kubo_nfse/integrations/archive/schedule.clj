(ns kubo-nfse.integrations.archive.schedule
  (:require
   [kubo-nfse.platform.queue.enqueue :refer [enqueue!]]))

(defn schedule!
  "Agenda o envio ao R2, em uma fila própria. Sem R2 configurado ninguém lê essa fila, e os envios
  esperam. Devolve nil se já houver um agendado."
  [tx xml-id delay-ms]
  (enqueue! tx {:queue      "archive"
                :kind       "archive_xml"
                :payload    {:xml-id (str xml-id)}
                :unique-key (str "archive_xml:" xml-id)
                :delay-ms   delay-ms}))
