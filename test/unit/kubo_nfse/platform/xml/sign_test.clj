(ns kubo-nfse.platform.xml.sign-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [kubo-nfse.modules.issuance.domain.build-dps :refer [build-dps]]
   [kubo-nfse.platform.xml.document :as document]
   [kubo-nfse.platform.xml.parse :refer [parse]]
   [kubo-nfse.platform.xml.schema-errors :refer [schema-errors]]
   [kubo-nfse.platform.xml.serialize :refer [serialize]]
   [kubo-nfse.platform.xml.sign :refer [sign]]
   [kubo-nfse.support.issuance :refer [emission full-request minimal-request taxpayer]]
   [kubo-nfse.support.pfx :as pfx])
  (:import
   (java.security.cert X509Certificate)
   (javax.xml.crypto.dsig XMLSignature XMLSignatureFactory)
   (javax.xml.crypto.dsig.dom DOMValidateContext)
   (org.w3c.dom Document Element)))

(defn- certificate [] (pfx/open {:cnpj "12ABC34501DE35"}))

(defn- signed [request]
  (sign (serialize (document/build "http://www.sped.fazenda.gov.br/nfse" (build-dps taxpayer emission request)))
        (certificate)))

(defn- text [^bytes xml] (String. xml "UTF-8"))

(defn- valid? [^bytes xml]
  (let [^Document document (parse xml)
        root      (.getDocumentElement document)
        ^Element target (.getFirstChild root)
        signature (.item (.getElementsByTagNameNS document XMLSignature/XMLNS "Signature") 0)
        key       (.getPublicKey ^X509Certificate (first (:chain (certificate))))
        context   (DOMValidateContext. key signature)]
    (.setIdAttribute target "Id" true)
    (.validate (.unmarshalXMLSignature (XMLSignatureFactory/getInstance "DOM") context) context)))

(deftest signed-dps
  (doseq [request [minimal-request full-request
                   (assoc-in minimal-request [:service :description] "Peças & <b> \"A\"\r\n]]> 😀 ação")]
          :let    [xml (signed request)]]
    (is (valid? xml))
    (is (= [] (schema-errors "xsd/1.02/DPS_v1.02.xsd" (parse xml))))))

(deftest signature-format
  (let [xml (text (signed minimal-request))]
    (is (str/includes? xml "</infDPS><Signature xmlns=\"http://www.w3.org/2000/09/xmldsig#\"><SignedInfo>") "irmã de infDPS")
    (is (str/includes? xml "<Reference URI=\"#DPS3550308212ABC34501DE3500001000000000000042\">"))
    (is (= ["http://www.w3.org/2001/10/xml-exc-c14n#"
            "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256"
            "http://www.w3.org/2000/09/xmldsig#enveloped-signature"
            "http://www.w3.org/2001/10/xml-exc-c14n#"
            "http://www.w3.org/2001/04/xmlenc#sha256"]
           (map second (re-seq #"Algorithm=\"([^\"]+)\"" xml))))
    (is (= 1 (count (re-seq #"<X509Certificate>" xml))))
    (is (not (re-find #"&#13;|\n" xml)) "base64 em uma linha só")))

(deftest tampering-invalidates-the-signature
  (let [xml (text (signed minimal-request))]
    (doseq [[from to] [["1500.50" "1500.51"] ["<tpAmb>2" "<tpAmb>1"] ["<serie>1<" "<serie> 1<"]]
            :let [changed (str/replace xml from to)]]
      (is (not= xml changed))
      (is (not (valid? (.getBytes changed "UTF-8"))) from))))

(deftest parser-refuses-doctype
  (testing "entidade externa"
    (is (thrown? org.xml.sax.SAXParseException
                 (parse (.getBytes "<!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/hosts\">]><a>&x;</a>"))))))
