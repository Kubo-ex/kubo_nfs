(ns kubo-nfse.modules.issuance.domain.build-dps-test
  "Toda DPS que montamos precisa passar no XSD oficial."
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [kubo-nfse.modules.issuance.domain.build-dps :refer [build-dps]]
   [kubo-nfse.modules.issuance.domain.fiscal-problems :refer [fiscal-problems]]
   [kubo-nfse.modules.issuance.domain.request :as request]
   [kubo-nfse.platform.validation :as validation]
   [kubo-nfse.platform.xml.document :as document]
   [kubo-nfse.platform.xml.schema-errors :refer [schema-errors]]
   [kubo-nfse.platform.xml.serialize :refer [serialize]]
   [kubo-nfse.support.issuance :refer [customer emission full-request minimal-request taxpayer]])
  (:import
   (javax.xml.parsers DocumentBuilderFactory)))

(def ^:private xsd "xsd/1.02/DPS_v1.02.xsd")
(def ^:private nfse-namespace "http://www.sped.fazenda.gov.br/nfse")

(defn- parse [^bytes xml]
  (.parse (.newDocumentBuilder (doto (DocumentBuilderFactory/newInstance) (.setNamespaceAware true)))
          (io/input-stream xml)))

(defn- xml [taxpayer request]
  (serialize (document/build nfse-namespace (build-dps taxpayer emission request))))

(defn- text-of [taxpayer request]
  (String. ^bytes (xml taxpayer request) "UTF-8"))

(defn- check
  "Pedido aceito pelas nossas regras e DPS válida no XSD depois de serializada e relida."
  [taxpayer request]
  (is (nil? (validation/error request/Schema request)))
  (is (nil? (fiscal-problems taxpayer request)))
  (is (= [] (schema-errors xsd (parse (xml taxpayer request))))))

(deftest minimal-dps
  (check taxpayer minimal-request)
  (is (= (str "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
              "<DPS versao=\"1.02\" xmlns=\"http://www.sped.fazenda.gov.br/nfse\">"
              "<infDPS Id=\"DPS3550308212ABC34501DE3500001000000000000042\">"
              "<tpAmb>2</tpAmb><dhEmi>2026-12-29T10:00:00-03:00</dhEmi><verAplic>kubo_nfse-teste</verAplic>"
              "<serie>1</serie><nDPS>42</nDPS><dCompet>2026-12-29</dCompet><tpEmit>1</tpEmit><finNFSe>0</finNFSe>"
              "<cLocEmi>3550308</cLocEmi>"
              "<prest><CNPJ>12ABC34501DE35</CNPJ><regTrib><opSimpNac>1</opSimpNac><regEspTrib>0</regEspTrib></regTrib></prest>"
              "<indDest>0</indDest>"
              "<serv><locPrest><cLocPrestacao>3550308</cLocPrestacao></locPrest><cServ><cTribNac>010101</cTribNac>"
              "<xDescServ>Desenvolvimento de software</xDescServ></cServ></serv>"
              "<valores><vServPrest><vServ>1500.50</vServ></vServPrest><trib><tribMun><tribISSQN>1</tribISSQN>"
              "<tpRetISSQN>1</tpRetISSQN></tribMun><totTrib><indTotTrib>0</indTotTrib></totTrib></trib></valores>"
              "</infDPS></DPS>")
         (text-of taxpayer minimal-request))))

(deftest environment
  (doseq [[environment code] {"production" "1" "homologation" "2"}]
    (is (str/includes? (String. ^bytes (serialize (document/build nfse-namespace
                                                                  (build-dps taxpayer
                                                                             (assoc emission :environment environment)
                                                                             minimal-request))) "UTF-8")
                       (str "<tpAmb>" code "</tpAmb>")))))

(deftest full-dps
  (check taxpayer full-request)
  (let [xml (text-of (assoc taxpayer :municipal-registration "123") full-request)]
    (doseq [fragment ["<IM>123</IM>" "<toma><CPF>52998224725</CPF><IM>987</IM><xNome>Tomador Fictício</xNome>"
                      "<vDescIncond>100.00</vDescIncond><vDescCond>0.50</vDescCond>"
                      "<tpRetISSQN>2</tpRetISSQN><pAliq>5.00</pAliq>"
                      "<vRetCP>165.06</vRetCP><vRetIRRF>22.51</vRetIRRF>"
                      "<vTotTribEst>0.00</vTotTribEst>"
                      "<indFinal>0</indFinal><cIndOp>100301</cIndOp>"
                      "<CST>000</CST><cClassTrib>000001</cClassTrib><gIBSCBS/>"]]
      (is (str/includes? xml fragment) fragment))))

(deftest every-variation-is-valid
  (testing "contribuintes"
    (doseq [regime ["none" "cooperative" "estimate" "municipal_microenterprise" "notary"
                    "self_employed" "professional_partnership" "other"]]
      (check (assoc taxpayer :special-tax-regime regime) minimal-request))
    (check (assoc taxpayer :document "52998224725" :document-type "cpf") minimal-request))
  (testing "Simples Nacional"
    (check (assoc taxpayer :simples-nacional "mei") minimal-request)
    (doseq [apuration ["all_in_simples" "iss_outside" "all_outside"]
            request   [minimal-request
                       (assoc minimal-request :approximate-taxes {:simples-percentage 6.72M})
                       (assoc minimal-request :customer customer
                              :iss {:taxation "taxable" :withheld-by "customer" :rate 2.01M})]]
      (check (assoc taxpayer :simples-nacional "me_epp") (assoc request :simples-apuration apuration))))
  (testing "ISS"
    (check taxpayer (assoc minimal-request :iss {:taxation "not_subject"}))
    (doseq [immunity ["public_entities" "religious" "nonprofit" "books" "music"]]
      (check taxpayer (assoc minimal-request :iss {:taxation "immune" :immunity immunity})))
    (doseq [rate [0 0.5M 2 5M 5.00M]]
      (check taxpayer (assoc minimal-request :iss {:taxation "taxable" :rate rate}))))
  (testing "valores"
    (doseq [amount [0.01M 1 10M 1000.10M 9999999999999.99M 1E+3M]]
      (check taxpayer (assoc-in minimal-request [:amounts :service] amount)))
    (check taxpayer (assoc minimal-request :approximate-taxes
                           {:percentages {:federal 13.45M :state 0 :municipal 2.9M}})))
  (testing "IBS/CBS sem grupo de tributação"
    (check taxpayer (assoc minimal-request :ibs-cbs {:tax-situation "410" :tax-classification "410001"}))))

(deftest free-text-is-escaped
  (let [description "Peças & <serviços> \"A\"\r\n]]> 😀 ação"
        request     (assoc-in minimal-request [:service :description] description)
        document    (parse (xml taxpayer request))]
    (check taxpayer request)
    (is (= "Peças & <serviços> \"A\"\n]]> 😀 ação"
           (.getTextContent (.item (.getElementsByTagName document "xDescServ") 0))))))

(deftest the-schema-rejects-what-is-wrong
  (is (seq (schema-errors xsd (document/build nfse-namespace [:DPS {:versao "1.02"} [:infDPS]]))))
  (is (seq (schema-errors xsd (document/build nfse-namespace
                                              (build-dps (assoc taxpayer :municipality-code "1") emission
                                                         minimal-request)))))
  (is (seq (schema-errors xsd (document/build "urn:outro" (build-dps taxpayer emission minimal-request))))))
