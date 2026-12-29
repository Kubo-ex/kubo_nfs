(ns kubo-nfse.modules.certificates.queries.get-certificate
  (:require
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Situação e dados públicos do certificado; o conteúdo nunca é devolvido."
  [{:keys [ds]} {:keys [api-client-id taxpayer-id certificate-id]}]
  (if-let [[certificate] (seq (query/run! ds {:select [:c.id :c.status :c.rejection-reason :c.can-query :c.can-sign
                                                       :c.subject :c.serial-number :c.not-before :c.not-after
                                                       :c.created-at :c.activated-at :c.revoked-at]
                                              :from   [[:certificates :c]]
                                              :join   [[:taxpayers :t] [:= :t.id :c.taxpayer-id]]
                                              :where  [:and
                                                       [:= :c.id certificate-id]
                                                       [:= :t.id taxpayer-id]
                                                       [:= :t.api-client-id api-client-id]]}))]
    {:ok certificate}
    {:error {:code :certificate-not-found}}))
