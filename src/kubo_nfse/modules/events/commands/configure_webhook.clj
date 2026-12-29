(ns kubo-nfse.modules.events.commands.configure-webhook
  (:require
   [kubo-nfse.modules.events.db.new-secret :as new-secret]
   [kubo-nfse.modules.events.domain.webhook-url :as webhook-url]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.validation :as validation]))

(defn- input-schema [private-network-allowed?]
  [:map {:closed true}
   [:url [:fn {:error/message "endereço https://, sem usuário nem #, de até 2000 caracteres"}
          #(webhook-url/valid? private-network-allowed? %)]]])

(defn- create!
  "Devolve o segredo, ou nil se o cliente já tem webhook."
  [ds upload-public-key api-client-id url]
  (let [{:keys [secret secret-enc]} (new-secret/generate upload-public-key api-client-id)]
    (when (seq (query/run! ds {:insert-into :webhooks
                               :values      [{:api-client-id api-client-id :url url :secret-enc secret-enc}]
                               :on-conflict [:api-client-id]
                               :do-nothing  true
                               :returning   [:api-client-id]}))
      secret)))

(defn execute
  "Cria o webhook do cliente ou muda o endereço. O segredo só é devolvido na criação; mudar o
  endereço o mantém."
  [{:keys [ds upload-public-key private-network-allowed?]} {:keys [api-client-id webhook]}]
  (if-let [error (validation/error (input-schema private-network-allowed?) webhook)]
    {:error error}
    (let [{:keys [url]} webhook]
      (if-let [secret (create! ds upload-public-key api-client-id url)]
        {:ok {:url url :secret secret}}
        (do (query/run! ds {:update :webhooks
                            :set    {:url url :last-failed-at nil :last-failure nil}
                            :where  [:= :api-client-id api-client-id]})
            {:ok {:url url}})))))
