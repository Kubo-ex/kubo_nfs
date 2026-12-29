(ns kubo-nfse.modules.municipalities.queries.list-municipalities
  (:require
   [kubo-nfse.modules.municipalities.domain.state :as state]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.validation :as validation]))

(def ^:private Filters
  [:map {:closed true}
   [:code {:optional true} [:re {:error/message "código IBGE, com 7 dígitos"} #"\A[0-9]{7}\z"]]
   [:state {:optional true} [:fn {:error/message "sigla do estado, em maiúsculas"} #(contains? state/all %)]]
   [:national-issuer {:optional true} [:enum {:error/message "true ou false"} "true" "false"]]])

(defn execute
  "Municípios da lista, por estado e nome. `filters` vem da URL, com valores em texto. Sem paginação:
  o país tem menos de 6 mil municípios."
  [{:keys [ds]} {:keys [filters]}]
  (if-let [error (validation/error Filters filters)]
    {:error error}
    (let [{:keys [code state national-issuer]} filters]
      {:ok {:municipalities
            (query/run! ds {:select   [:code :name :state :national-issuer :updated-at]
                            :from     [:municipalities]
                            :where    [:and
                                       (when code [:= :code code])
                                       (when state [:= :state state])
                                       (when national-issuer [:= :national-issuer (= "true" national-issuer)])]
                            :order-by [:state :name :code]})}})))
