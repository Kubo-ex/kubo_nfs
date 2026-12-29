(ns kubo-nfse.platform.xml.parse
  (:import
   (java.io ByteArrayInputStream)
   (javax.xml.parsers DocumentBuilderFactory)
   (org.w3c.dom Document)
   (org.xml.sax ErrorHandler)))

(def ^:private throw-errors
  "O padrão do JDK escreve o erro no console antes de lançar."
  (reify ErrorHandler
    (warning [_ _])
    (error [_ e] (throw e))
    (fatalError [_ e] (throw e))))

(defn parse
  "Documento DOM a partir dos bytes. Recusa DOCTYPE, o que impede entidades externas e expansões."
  ^Document [^bytes xml]
  (let [factory (doto (DocumentBuilderFactory/newNSInstance)
                  (.setFeature "http://apache.org/xml/features/disallow-doctype-decl" true))
        builder (doto (.newDocumentBuilder factory)
                  (.setErrorHandler throw-errors))]
    (.parse builder (ByteArrayInputStream. xml))))
