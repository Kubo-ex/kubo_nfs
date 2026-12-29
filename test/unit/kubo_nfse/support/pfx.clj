(ns kubo-nfse.support.pfx
  "Certificados fictícios no formato ICP-Brasil, criados na hora pelo keytool do JDK. Nenhum é
  gravado no repositório."
  (:require
   [clojure.java.io :as io]
   [clojure.java.shell :as shell]
   [kubo-nfse.platform.crypto.pkcs12 :as pkcs12])
  (:import
   (java.nio.file Files)
   (java.util HexFormat)))

(def password "s3nha-de-teste")

(defn- tlv ^bytes [tag ^bytes content]
  (byte-array (concat [tag (alength content)] content)))

(defn- other-name [oid-suffix ^String value]
  (tlv 0xA0 (byte-array (concat (tlv 0x06 (byte-array [0x60 0x4C 1 3 oid-suffix]))
                                (tlv 0xA0 (tlv 0x04 (.getBytes value "ISO-8859-1")))))))

(defn- alternative-name [{:keys [cnpj cpf]}]
  (.formatHex (HexFormat/of)
              (tlv 0x30 (if cnpj
                          (other-name 3 cnpj)
                          (other-name 1 (str "01011980" cpf "00000000000"))))))

(def create
  "Bytes de um .pfx. Opções: :cnpj ou :cpf, :server? (localhost), :name, :start (deslocamento do keytool) e :days."
  (memoize
   (fn [{:keys [cnpj cpf server? name start days] :or {name "EMPRESA FICTICIA" start "-1d" days 30} :as options}]
     (let [directory (.toFile (Files/createTempDirectory "kubo-pfx" (make-array java.nio.file.attribute.FileAttribute 0)))
           file      (io/file directory "teste.pfx")
           {:keys [exit out err]}
           (apply shell/sh
                  (str (io/file (System/getProperty "java.home") "bin" "keytool"))
                  "-genkeypair" "-alias" "titular" "-keyalg" "RSA" "-keysize" "2048"
                  "-dname" (str "CN=" name) "-startdate" start "-validity" (str days)
                  "-storetype" "PKCS12" "-storepass" password "-keystore" (str file)
                  (cond
                    server?       ["-ext" "SAN=dns:localhost"]
                    (or cnpj cpf) ["-ext" (str "2.5.29.17=" (alternative-name options))]))]
       (when-not (zero? exit)
         (throw (ex-info (str "keytool falhou: " out err) {})))
       (try
         (Files/readAllBytes (.toPath file))
         (finally (.delete file) (.delete directory)))))))

(defn open
  "Certificado aberto, como o cofre entrega: {:private-key Secret :chain […]}."
  [options]
  (:ok (pkcs12/read-pfx (create options) (.toCharArray ^String password))))
