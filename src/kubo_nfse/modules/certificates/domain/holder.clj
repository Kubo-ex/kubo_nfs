(ns kubo-nfse.modules.certificates.domain.holder
  "Titular de um certificado ICP-Brasil: o CNPJ ou CPF fica em um campo próprio (otherName)
  do nome alternativo ou, em certificados antigos, no fim do nome: \"EMPRESA:12345678000195\"."
  (:require
   [clojure.string :as str])
  (:import
   (java.nio.charset StandardCharsets)
   (java.security.cert X509Certificate)))

(def ^:private cnpj-oid "2.16.76.1.3.3")
(def ^:private person-oid "2.16.76.1.3.1")

(defn- der-text
  "Texto de um valor DER curto (etiqueta, tamanho, conteúdo)."
  [value]
  (if (bytes? value)
    (when (and (> (alength ^bytes value) 2) (nat-int? (aget ^bytes value 1)))
      (String. ^bytes value 2 (- (alength ^bytes value) 2) StandardCharsets/ISO_8859_1))
    value))

(defn- other-names [^X509Certificate certificate]
  (into {}
        (for [[type _ oid value] (.getSubjectAlternativeNames certificate)
              :when (and (= 0 type) oid)]
          [oid (der-text value)])))

(defn document
  "CNPJ (14) ou CPF (11) do titular; nil se o certificado não trouxer nenhum."
  [^X509Certificate certificate]
  (let [names  (other-names certificate)
        cnpj   (some-> (names cnpj-oid) str/trim str/upper-case)
        person (names person-oid)] ; nascimento (8) + CPF (11) + outros
    (cond
      (and cnpj (re-matches #"[0-9A-Z]{14}" cnpj))
      cnpj

      (and person (re-find #"\A[0-9]{19}" person))
      (subs person 8 19)

      :else
      (second (re-find #"CN=[^,]*:([0-9A-Z]{14}|[0-9]{11})(?:,|\z)"
                       (.getName (.getSubjectX500Principal certificate)))))))
