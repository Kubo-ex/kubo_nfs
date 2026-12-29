(ns kubo-nfse.modules.issuance.domain.nfse
  "Leitura da NFS-e devolvida pela Sefin, que traz dentro dela a DPS de origem."
  (:import
   (org.w3c.dom Document Element Node)))

(defn- text
  "Texto do primeiro elemento com este nome, em qualquer nível."
  [^Document document tag]
  (some-> ^Node (.item (.getElementsByTagNameNS document "*" tag) 0) .getTextContent))

(defn number [nfse]
  (text nfse "nNFSe"))

(defn- origin [^Document document]
  (when-let [^Element dps (.item (.getElementsByTagNameNS document "*" "infDPS") 0)]
    (mapv #(some-> ^Node (.item (.getElementsByTagNameNS dps "*" %) 0) .getTextContent)
          ["dhEmi" "verAplic" "vServ"])))

(defn issued-from?
  "A nota veio desta DPS? Outro sistema pode já ter usado a mesma série e número da empresa: a nota
  encontrada teria o mesmo identificador de DPS, mas seria outra."
  [dps nfse]
  (let [expected (origin dps)]
    (and (some? expected) (= expected (origin nfse)))))
