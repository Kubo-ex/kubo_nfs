(ns kubo-nfse.modules.issuance.commands.resume-issuances
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.modules.issuance.db.schedule :refer [schedule!]]
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Reagenda as emissões sem resultado cujo job acabou: tentativas esgotadas ou worker que caiu na
  última. Uma nota pode existir na Sefin, então nenhuma emissão é abandonada. As que já têm job na
  fila não são afetadas."
  [{:keys [ds]} {:keys [idle-ms]}]
  (let [resumed (vec (for [{:keys [id status]} (query/run! ds {:select [:id :status]
                                                               :from   [:issuances]
                                                               :where  [:and
                                                                        [:in :status [[:inline "received"] [:inline "signed"]
                                                                                      [:inline "sent"] [:inline "retrying"]
                                                                                      [:inline "cancel-requested"]]]
                                                                        [:< :updated-at [:- [:now] [:* idle-ms [:raw "interval '1 millisecond'"]]]]]})
                           :when (schedule! ds (case status "received" "sign_dps" "cancel-requested" "cancel_nfse" "submit_dps") id)]
                       (do (log/warn "Emissão retomada" (str id) status)
                           id)))]
    {:ok {:resumed resumed}}))
