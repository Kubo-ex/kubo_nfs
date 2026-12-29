(ns kubo-nfse.modules.issuance.db.find-issuance
  (:require
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]))

(defn find-issuance
  "Emissão para uso do worker, se estiver em um dos `statuses`; nil se já saiu deles."
  [ds id statuses]
  (some-> (first (query/run! ds {:select [:id :api-client-id :taxpayer-id :environment :status :input :taxpayer
                                          :dps-id :series :number :issued-at]
                                 :from   [:issuances]
                                 :where  [:and [:= :id id] [:in :status statuses]]}))
          (update :input jsonb/decode)
          (update :taxpayer jsonb/decode)))
