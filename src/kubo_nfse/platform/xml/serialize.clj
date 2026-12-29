(ns kubo-nfse.platform.xml.serialize
  (:import
   (java.io ByteArrayOutputStream)
   (javax.xml.transform OutputKeys TransformerFactory)
   (javax.xml.transform.dom DOMSource)
   (javax.xml.transform.stream StreamResult)
   (org.w3c.dom Document)))

(defn serialize
  "Bytes UTF-8 do documento, sem indentação: espaços a mais invalidariam a assinatura."
  ^bytes [^Document document]
  (.setXmlStandalone document true) ; sem isto, o cabeçalho sai com standalone="no"
  (let [output (ByteArrayOutputStream.)]
    (doto (.newTransformer (TransformerFactory/newInstance))
      (.setOutputProperty OutputKeys/ENCODING "UTF-8")
      (.setOutputProperty OutputKeys/INDENT "no")
      (.transform (DOMSource. document) (StreamResult. output)))
    (.toByteArray output)))
