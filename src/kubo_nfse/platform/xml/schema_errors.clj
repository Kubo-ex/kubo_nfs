(ns kubo-nfse.platform.xml.schema-errors
  (:require
   [clojure.java.io :as io])
  (:import
   (javax.xml XMLConstants)
   (javax.xml.transform.dom DOMSource)
   (javax.xml.validation Schema SchemaFactory)
   (org.w3c.dom Document)
   (org.xml.sax ErrorHandler SAXParseException)))

(def ^:private load-schema
  "Esquema compilado, reaproveitado entre chamadas (é seguro entre threads). Os arquivos incluídos
  só podem vir do disco ou do jar, nunca da rede."
  (memoize
   (fn [resource]
     (let [factory (doto (SchemaFactory/newInstance XMLConstants/W3C_XML_SCHEMA_NS_URI)
                     (.setFeature XMLConstants/FEATURE_SECURE_PROCESSING true)
                     (.setProperty XMLConstants/ACCESS_EXTERNAL_SCHEMA "file,jar:file")
                     (.setProperty XMLConstants/ACCESS_EXTERNAL_DTD ""))]
       (.newSchema factory (or (io/resource resource)
                               (throw (ex-info "XSD não encontrado" {:resource resource}))))))))

(defn schema-errors
  "Mensagens dos erros do documento em relação ao XSD; vazio se for válido. As mensagens podem
  conter dados do contribuinte: não registrar em log."
  [resource ^Document document]
  (let [errors    (atom [])
        collect!  (fn [^SAXParseException e] (swap! errors conj (ex-message e)))
        validator (.newValidator ^Schema (load-schema resource))]
    (.setErrorHandler validator (reify ErrorHandler
                                  (warning [_ _])
                                  (error [_ e] (collect! e))
                                  (fatalError [_ e] (collect! e))))
    (.validate validator (DOMSource. document))
    @errors))
