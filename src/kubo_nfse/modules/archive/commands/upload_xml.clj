(ns kubo-nfse.modules.archive.commands.upload-xml
  (:require
   [kubo-nfse.integrations.archive.upload :refer [upload!]]
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Leva um XML para o R2 e só então apaga a cópia do banco. Já enviado, não faz nada."
  [{:keys [ds archive]} {:keys [xml-id]}]
  (let [pending         [:and [:= :id xml-id] [:<> :content nil]]
        [xml]           (query/run! ds {:select [:environment :object-hash :content]
                                        :from   :archived-xmls
                                        :where  pending})
        {:keys [error]} (when xml (upload! (:store archive) xml))]
    (if error
      {:error error}
      (do (when xml
            (query/run! ds {:update :archived-xmls
                            :set    {:content nil :archived-at [:now] :verified-at [:now]}
                            :where  pending}))
          {:ok {:id xml-id}}))))
