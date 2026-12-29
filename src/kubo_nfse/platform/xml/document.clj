(ns kubo-nfse.platform.xml.document
  (:import
   (javax.xml.parsers DocumentBuilderFactory)
   (org.w3c.dom Document Element)))

(defn- append! [^Document document ^Element parent namespace-uri [tag & content]]
  (let [element    (.createElementNS document namespace-uri (name tag))
        attributes (when (map? (first content)) (first content))]
    (doseq [[attribute value] attributes]
      (.setAttribute element (name attribute) value))
    (doseq [child (if attributes (rest content) content)
            :when (some? child)]
      (if (string? child)
        (.appendChild element (.createTextNode document child))
        (append! document element namespace-uri child)))
    (.appendChild (or parent document) element)))

(defn build
  "Cria um documento DOM a partir de `[:tag {atributos}? & filhos]`. Filhos são textos, outros
  elementos ou nil, que é ignorado. O DOM escapa os textos."
  ^Document [namespace-uri tree]
  (let [document (.newDocument (.newDocumentBuilder (DocumentBuilderFactory/newNSInstance)))]
    (append! document nil namespace-uri tree)
    document))
