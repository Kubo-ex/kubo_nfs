(ns kubo-nfse.modules.issuance.jobs
  (:require
   [kubo-nfse.modules.issuance.commands.cancel-nfse :as cancel-nfse]
   [kubo-nfse.modules.issuance.commands.resume-issuances :as resume-issuances]
   [kubo-nfse.modules.issuance.commands.sign-dps :as sign-dps]
   [kubo-nfse.modules.issuance.commands.submit-dps :as submit-dps]
   [kubo-nfse.platform.scheduler :as scheduler]))

(defn handlers
  "Tipo de job → tratador."
  [deps]
  (let [input (fn [{:keys [payload]}] {:issuance-id (parse-uuid (:issuance-id payload))})]
    {"sign_dps"   #(sign-dps/execute deps (input %))
     "submit_dps" #(submit-dps/execute deps (input %))
     "cancel_nfse" #(cancel-nfse/execute deps (input %))}))

(def ^:private resume-interval-ms (* 5 60 1000))

(defn start-resuming!
  "Devolve o agendador, para ser parado depois."
  [deps]
  (scheduler/start! "retomada de emissões" resume-interval-ms
                    #(resume-issuances/execute deps {:idle-ms resume-interval-ms})))
