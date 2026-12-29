(ns kubo-nfse.modules.api-clients.commands.register-client
  (:require
   [clojure.string :as str]
   [kubo-nfse.platform.crypto.api-key :as api-key]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.secret :as secret]
   [kubo-nfse.platform.validation :as validation]))

(def ^:private Input
  [:map {:closed true}
   [:name [:and [:string {:max 200}]
           [:fn {:error/message "não pode ser vazio"} (complement str/blank?)]]]])

(defn execute
  "Cria um cliente de API. A chave só é devolvida aqui; depois, resta apenas o hash."
  [{:keys [ds]} input]
  (if-let [error (validation/error Input input)]
    {:error error}
    (let [id  (random-uuid)
          key (api-key/generate)]
      (query/run! ds {:insert-into :api-clients
                      :values      [{:id           id
                                     :name         (:name input)
                                     :api-key-hash (api-key/digest (secret/reveal key))}]})
      {:ok {:id id :api-key key}})))
