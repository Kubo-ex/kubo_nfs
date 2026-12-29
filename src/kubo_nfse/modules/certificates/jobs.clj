(ns kubo-nfse.modules.certificates.jobs
  (:require
   [kubo-nfse.modules.certificates.commands.activate-certificate :as activate-certificate]))

(defn handlers
  "Tipo de job → tratador."
  [deps]
  {"activate_certificate"
   (fn [{:keys [payload]}]
     (activate-certificate/execute deps {:certificate-id (parse-uuid (:certificate-id payload))}))})
