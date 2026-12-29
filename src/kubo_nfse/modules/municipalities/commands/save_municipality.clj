(ns kubo-nfse.modules.municipalities.commands.save-municipality
  (:require
   [clojure.string :as str]
   [kubo-nfse.modules.municipalities.domain.state :as state]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.validation :as validation]))

(def ^:private Input
  [:map {:closed true}
   [:name [:and
           [:string {:max 100}]
           [:fn {:error/message "não pode ficar vazio"} (complement str/blank?)]]]
   [:national-issuer :boolean]])

(defn- problem [code municipality]
  (cond-> (validation/error Input municipality)
    (nil? (state/from-code code)) (-> (assoc :code :invalid-input)
                                      (assoc-in [:details :code] ["código IBGE de município, com 7 dígitos"]))))

(defn execute
  "Inclui o município ou atualiza o que já existe. O estado vem do código."
  [{:keys [ds]} {:keys [code municipality]}]
  (if-let [error (problem code municipality)]
    {:error error}
    (let [values {:name            (str/trim (:name municipality))
                  :national-issuer (:national-issuer municipality)
                  :state           (state/from-code code)
                  :updated-at      [:now]}]
      {:ok (first (query/run! ds {:insert-into   :municipalities
                                  :values        [(assoc values :code code)]
                                  :on-conflict   [:code]
                                  :do-update-set values
                                  :returning     [:code :name :state :national-issuer :updated-at]}))})))
