(ns kubo-nfse.modules.issuance.domain.build-cancellation-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is]]
   [kubo-nfse.modules.issuance.domain.build-cancellation :refer [build-cancellation]]
   [kubo-nfse.modules.issuance.domain.layout :as layout]
   [kubo-nfse.platform.xml.document :as document]
   [kubo-nfse.platform.xml.parse :refer [parse]]
   [kubo-nfse.platform.xml.schema-errors :refer [schema-errors]]
   [kubo-nfse.platform.xml.serialize :refer [serialize]]
   [kubo-nfse.platform.xml.sign :refer [sign]]
   [kubo-nfse.support.pfx :as pfx])
  (:import
   (java.time OffsetDateTime)))

(def ^:private access-key "35503082212ABC34501DE35000000000000000000004200000")

(def ^:private cancellation
  {:environment  "homologation"
   :access-key   access-key
   :document     "12ABC34501DE35"
   :reason       "issuance_error"
   :description  "  Valor informado errado & <corrigido>\r\n "
   :requested-at (OffsetDateTime/parse "2026-12-29T10:00:00-03:00")})

(defn- signed [changes]
  (sign (serialize (document/build layout/namespace-uri
                                   (build-cancellation (merge cancellation changes))))
        (pfx/open {:cnpj "12ABC34501DE35"})))

(defn- errors [xml]
  (schema-errors "xsd/1.02/pedRegEvento_v1.02.xsd" (parse xml)))

(deftest signed-request-is-valid
  (doseq [changes [{} {:reason "service_not_provided"} {:reason "other"} {:environment "production"}
                   {:document "52998224725"} {:description (apply str (repeat 255 "ç"))}]]
    (is (= [] (errors (signed changes))) (pr-str changes)))
  (is (seq (errors (signed {:description "curto"}))) "o XSD exige 15 caracteres"))

(deftest contents
  (let [xml (String. ^bytes (signed {}) "UTF-8")]
    (doseq [fragment [(str "<infPedReg Id=\"PRE" access-key "101101\">")
                      "<tpAmb>2</tpAmb>" "<dhEvento>2026-12-29T10:00:00-03:00</dhEvento>"
                      "<CNPJAutor>12ABC34501DE35</CNPJAutor>"
                      "<cMotivo>1</cMotivo><xMotivo>Valor informado errado &amp; &lt;corrigido&gt;</xMotivo>"
                      "</infPedReg><Signature "]]
      (is (str/includes? xml fragment) fragment))))
