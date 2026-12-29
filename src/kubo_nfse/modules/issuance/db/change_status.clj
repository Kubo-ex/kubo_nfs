(ns kubo-nfse.modules.issuance.db.change-status
  (:require
   [kubo-nfse.modules.issuance.domain.state :as state]
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]))

(defn change-status!
  "Muda o estado e grava o histórico. Devolve false, sem mudar nada, se o estado já não for o lido:
  outro job chegou antes. `options`: {:changes colunas :detail dados do histórico}."
  [tx {:keys [id status]} to {:keys [changes detail]}]
  (let [changed? (seq (query/run! tx {:update    :issuances
                                      :set       (merge {:updated-at [:now]}
                                                        changes
                                                        {:status (name (state/transition (keyword status) to))})
                                      :where     [:and [:= :id id] [:= :status status]]
                                      :returning [:id]}))]
    (when changed?
      (query/run! tx {:insert-into :issuance-events
                      :values      [{:issuance-id id
                                     :from-status status
                                     :to-status   (name to)
                                     :detail      (some-> detail jsonb/encode)}]}))
    (boolean changed?)))
