(ns kubo-nfse.modules.issuance.domain.build-cancellation
  (:require
   [kubo-nfse.modules.issuance.domain.layout :as layout]
   [kubo-nfse.shared.document :as document]))

(def event-code "101101")

(defn build-cancellation
  "Pedido de registro do evento de cancelamento, como árvore de elementos. `cancellation`:
  {:environment :access-key :document :reason :description :requested-at (OffsetDateTime)}."
  [{:keys [environment access-key reason description requested-at] provider :document}]
  [:pedRegEvento {:versao "1.02"}
   [:infPedReg {:Id (str "PRE" access-key event-code)}
    [:tpAmb (layout/environment-code environment)]
    [:verAplic layout/application]
    [:dhEvento (layout/timestamp requested-at)]
    [(case (document/kind provider) "cpf" :CPFAutor "cnpj" :CNPJAutor) provider]
    [:chNFSe access-key]
    [:e101101
     [:xDesc "Cancelamento de NFS-e"]
     [:cMotivo ({"issuance_error" "1" "service_not_provided" "2" "other" "9"} reason)]
     [:xMotivo (layout/text description)]]]])
