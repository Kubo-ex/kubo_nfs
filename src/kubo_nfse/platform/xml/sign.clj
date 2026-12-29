(ns kubo-nfse.platform.xml.sign
  (:require
   [clojure.string :as str]
   [kubo-nfse.platform.secret :as secret]
   [kubo-nfse.platform.xml.parse :refer [parse]]
   [kubo-nfse.platform.xml.serialize :refer [serialize]])
  (:import
   (java.security PrivateKey)
   (javax.xml.crypto.dsig CanonicalizationMethod DigestMethod SignatureMethod Transform XMLSignature XMLSignatureFactory)
   (javax.xml.crypto.dsig.dom DOMSignContext)
   (javax.xml.crypto.dsig.spec C14NMethodParameterSpec TransformParameterSpec)
   (org.w3c.dom Document Element Node)))

;; A confirmar na primeira emissão em homologação (docs/specs/assinatura.md).
(def ^:private signature-algorithm SignatureMethod/RSA_SHA256)
(def ^:private digest-algorithm DigestMethod/SHA256)
(def ^:private canonicalization CanonicalizationMethod/EXCLUSIVE)

(defn- signed-info [^XMLSignatureFactory factory id]
  (let [transforms [(.newTransform factory Transform/ENVELOPED ^TransformParameterSpec (identity nil))
                    (.newTransform factory canonicalization ^TransformParameterSpec (identity nil))]
        reference  (.newReference factory (str "#" id) (.newDigestMethod factory digest-algorithm nil)
                                  transforms nil nil)]
    (.newSignedInfo factory
                    (.newCanonicalizationMethod factory canonicalization ^C14NMethodParameterSpec (identity nil))
                    (.newSignatureMethod factory signature-algorithm nil)
                    [reference])))

(defn- key-info [^XMLSignatureFactory factory certificate]
  (let [key-info-factory (.getKeyInfoFactory factory)]
    (.newKeyInfo key-info-factory [(.newX509Data key-info-factory [certificate])])))

(defn- remove-line-breaks!
  "O JDK quebra o base64 em linhas com CR, que sairia no XML como `&#13;`. Estes dois elementos não
  são cobertos pela assinatura."
  [^Element root]
  (doseq [tag ["SignatureValue" "X509Certificate"]
          :let [^Node node (.item (.getElementsByTagNameNS root XMLSignature/XMLNS tag) 0)]]
    (.setTextContent node (str/replace (.getTextContent node) #"\s" ""))))

(defn sign
  "Assina (XMLDSig) o primeiro elemento dentro da raiz, identificado pelo atributo `Id`, e põe a
  `Signature` logo depois dele. Recebe e devolve bytes: o resultado não pode ser reformatado.

  Assina o XML relido, e não o DOM montado em memória, no qual faltam as declarações de namespace
  que entram no cálculo."
  ^bytes [^bytes xml {:keys [private-key chain]}]
  (let [document (parse xml)
        root     (.getDocumentElement ^Document document)
        ^Element target (.getFirstChild root)
        factory  (XMLSignatureFactory/getInstance "DOM")
        context  (DOMSignContext. ^PrivateKey (secret/reveal private-key) root)]
    (.setIdAttribute target "Id" true)
    (.sign (.newXMLSignature factory
                             (signed-info factory (.getAttribute target "Id"))
                             (key-info factory (first chain)))
           context)
    (remove-line-breaks! root)
    (serialize document)))
