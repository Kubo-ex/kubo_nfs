(ns kubo-nfse.modules.certificates.db.revoke
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn revoke!
  "Revoga os certificados que atendem à condição e apaga o envio pendente. Devolve os ids.
  O conteúdo guardado é apagado pelo cofre."
  [tx condition]
  (mapv :id (query/run! tx {:update    :certificates
                            :set       {:status "revoked" :upload-enc nil :revoked-at [:now]}
                            :where     [:and [:in :status ["pending" "active"]] condition]
                            :returning [:id]})))
