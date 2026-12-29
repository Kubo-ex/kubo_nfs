(ns kubo-nfse.modules.certificates.commands.revoke-certificate
  (:require
   [kubo-nfse.integrations.vault.destroy :as vault-destroy]
   [kubo-nfse.modules.certificates.db.lock-taxpayer :refer [lock-taxpayer!]]
   [kubo-nfse.modules.certificates.db.revoke :refer [revoke!]]
   [kubo-nfse.modules.certificates.queries.get-certificate :as get-certificate]
   [next.jdbc :as jdbc]))

(defn execute
  "Revoga na hora e apaga o conteúdo cifrado. O histórico de uso permanece. Repetir não é erro."
  [{:keys [ds] :as deps} {:keys [taxpayer-id certificate-id] :as input}]
  (let [{:keys [error]} (get-certificate/execute deps input)]
    (if error
      {:error error}
      (do (jdbc/with-transaction [tx ds]
            (lock-taxpayer! tx taxpayer-id)
            (vault-destroy/destroy! tx (revoke! tx [:= :id certificate-id])))
          (get-certificate/execute deps input)))))
