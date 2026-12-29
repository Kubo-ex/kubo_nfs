(ns kubo-nfse.integrations.vault.destroy
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn destroy!
  "Apaga o conteúdo dos certificados. Não precisa da chave mestra, então a api também pode usar."
  [tx certificate-ids]
  (when (seq certificate-ids)
    (query/run! tx {:delete-from :certificate-secrets
                    :where       [:in :certificate-id certificate-ids]})))
