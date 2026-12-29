(ns kubo-nfse.modules.archive.jobs
  (:require
   [kubo-nfse.modules.archive.commands.resume-uploads :as resume-uploads]
   [kubo-nfse.modules.archive.commands.upload-xml :as upload-xml]
   [kubo-nfse.modules.archive.commands.verify-xmls :as verify-xmls]
   [kubo-nfse.platform.scheduler :as scheduler]))

(defn handlers
  "Tipo de job → tratador. Rodam na fila `archive`, só com o R2 configurado."
  [deps]
  {"archive_xml" (fn [{:keys [payload]}]
                   (upload-xml/execute deps {:xml-id (parse-uuid (:xml-id payload))}))})

(def ^:private interval-ms (* 60 60 1000))

(defn start-maintenance!
  "Devolve o agendador, para ser parado depois."
  [deps]
  (scheduler/start! "manutenção dos XMLs no R2" interval-ms
                    #(do (resume-uploads/execute deps {})
                         (verify-xmls/execute deps {:limit 20}))))
