(ns kubo-nfse.modules.issuance.domain.dps-id)

(defn- pad [length value]
  (let [text (str value)]
    (when (> (count text) length)
      (throw (ex-info "Valor não cabe no identificador da DPS" {:length length})))
    (str (apply str (repeat (- length (count text)) "0")) text)))

(defn build
  "Identificador da DPS, 45 posições (docs/specs/identificadores.md)."
  [{:keys [municipality-code document document-type]} {:keys [series number]}]
  (str "DPS"
       municipality-code
       (case document-type "cpf" "1" "cnpj" "2")
       (pad 14 document)
       (pad 5 series)
       (pad 15 number)))
