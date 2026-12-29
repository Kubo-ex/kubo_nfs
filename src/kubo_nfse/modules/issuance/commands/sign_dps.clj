(ns kubo-nfse.modules.issuance.commands.sign-dps
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.integrations.vault.open :refer [open!]]
   [kubo-nfse.modules.issuance.db.change-status :refer [change-status!]]
   [kubo-nfse.modules.issuance.db.conclude :refer [conclude!]]
   [kubo-nfse.modules.issuance.db.find-issuance :refer [find-issuance]]
   [kubo-nfse.modules.issuance.db.save-document :refer [save-document!]]
   [kubo-nfse.modules.issuance.db.schedule :refer [schedule!]]
   [kubo-nfse.modules.issuance.domain.build-dps :refer [build-dps]]
   [kubo-nfse.platform.xml.document :as document]
   [kubo-nfse.platform.xml.schema-errors :refer [schema-errors]]
   [kubo-nfse.platform.xml.serialize :refer [serialize]]
   [kubo-nfse.platform.xml.sign :refer [sign]]
   [next.jdbc :as jdbc])
  (:import
   (java.sql Timestamp)
   (java.time ZoneId)))

(def ^:private application "kubo_nfse")

(defn- offset-date-time [^Timestamp timestamp]
  (.toOffsetDateTime (.atZone (.toInstant timestamp) (ZoneId/of "America/Sao_Paulo"))))

(defn- build [{:keys [taxpayer input environment series number issued-at]}]
  (document/build "http://www.sped.fazenda.gov.br/nfse"
                  (build-dps taxpayer
                             {:environment environment
                              :series      series
                              :number      number
                              :issued-at   (offset-date-time issued-at)
                              :application application}
                             input)))

(defn- fail! [ds issuance reason]
  (conclude! ds issuance :failed {:changes {:failure-reason reason} :details {:reason reason}}))

(defn- save-signed! [ds {:keys [id] :as issuance} xml]
  (jdbc/with-transaction [tx ds]
    (when (change-status! tx issuance :signed {})
      (save-document! tx id "dps" xml)
      (schedule! tx "submit_dps" id))))

(defn execute
  "Monta, confere no XSD e assina a DPS de um pedido recebido, e agenda o envio. Seguro se repetido."
  [{:keys [ds keyring]} {:keys [issuance-id]}]
  (when-let [{:keys [id taxpayer-id] :as issuance} (find-issuance ds issuance-id ["received"])]
    (let [dps    (build issuance)
          errors (schema-errors "xsd/1.02/DPS_v1.02.xsd" dps)]
      (if (seq errors)
        ;; As mensagens podem ter dados do contribuinte; o pedido guardado permite reproduzir.
        (do (log/error "DPS fora do XSD na emissão" (str id) "com" (count errors) "erros")
            (fail! ds issuance "invalid_dps"))
        (let [{certificate :ok error :error} (open! ds keyring {:taxpayer-id taxpayer-id
                                                                :purpose     "sign_dps"
                                                                :reference   id})]
          (if error
            (fail! ds issuance "certificate_unavailable")
            (save-signed! ds issuance (sign (serialize dps) certificate)))))))
  {:ok {:id issuance-id}})
