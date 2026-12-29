(ns kubo-nfse.key-files
  "Cria os env files com a chave do administrador e as da custódia de certificados (ADR-0007)."
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [kubo-nfse.platform.crypto.api-key :as api-key]
   [kubo-nfse.platform.crypto.custody-keys :as custody-keys]
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.nio.file Files OpenOption StandardOpenOption)
   (java.nio.file.attribute FileAttribute PosixFilePermissions)
   (java.time LocalDate)))

(def ^:private owner-only
  (into-array FileAttribute [(PosixFilePermissions/asFileAttribute (PosixFilePermissions/fromString "rw-------"))]))

(defn- write-new!
  "Só o dono lê. Falha se o arquivo já existir."
  [file & lines]
  (let [path (.toPath ^java.io.File file)]
    (Files/createFile path owner-only)
    (Files/writeString path (str (str/join "\n" lines) "\n")
                       (into-array OpenOption [StandardOpenOption/WRITE]))))

(defn- admin-key-lines []
  ["# Chave do administrador: cria, troca e bloqueia os clientes de API."
   (str "ADMIN_API_KEY=" (secret/reveal (api-key/generate)))])

(defn- xml-key-lines [xml-keks]
  ["# Chave mestra dos XMLs: a mesma em .env.api e .env.worker. Sem ela, nenhum XML guardado abre."
   (str "XML_KEKS=" xml-keks)])

(defn- new-key-id []
  (str "k" (str/replace (str (LocalDate/now)) "-" "")))

(defn- value-of [file variable]
  (second (re-find (re-pattern (str "(?m)^" variable "=(.+)$")) (slurp file))))

(defn- append! [file lines]
  (spit file (str (when-not (str/ends-with? (slurp file) "\n") "\n") (str/join "\n" lines) "\n") :append true))

(defn add-missing-keys!
  "Acrescenta a env files antigos as chaves criadas em versões mais novas, sem mudar o que já existe.
  Devolve o que acrescentou."
  [directory]
  (let [api      (io/file directory ".env.api")
        worker   (io/file directory ".env.worker")
        existing (into #{} (keep #(value-of % "XML_KEKS")) [api worker])
        xml-keks (or (first existing) (secret/reveal (custody-keys/generate-keks (new-key-id))))
        missing  (cond-> []
                   (nil? (value-of api "ADMIN_API_KEY")) (conj [api "ADMIN_API_KEY" (admin-key-lines)])
                   (nil? (value-of api "XML_KEKS"))      (conj [api "XML_KEKS" (xml-key-lines xml-keks)])
                   (nil? (value-of worker "XML_KEKS"))   (conj [worker "XML_KEKS" (xml-key-lines xml-keks)]))]
    (when (< 1 (count existing))
      (throw (ex-info "XML_KEKS está diferente em .env.api e .env.worker. Nada foi alterado." {})))
    (vec (for [[^java.io.File file variable lines] missing]
           (do (append! file lines)
               (str variable " em " (.getName file)))))))

(defn create!
  "Escreve .env.api e .env.worker em `directory`. Recusa se algum já existir: perder uma chave mestra
  inutiliza o que ela cifrou."
  [directory]
  (let [api      (io/file directory ".env.api")
        worker   (io/file directory ".env.worker")
        keys     (custody-keys/generate (new-key-id))
        xml-keks (secret/reveal (custody-keys/generate-keks (new-key-id)))]
    (doseq [^java.io.File file [api worker] :when (.exists file)]
      (throw (ex-info (str "Já existe: " file ". Nada foi alterado.") {})))
    (apply write-new! worker
           "# Só o worker recebe este arquivo. Guarde uma cópia fora do servidor."
           (str "CERTIFICATE_KEKS=" (secret/reveal (:keks keys)))
           (str "UPLOAD_PRIVATE_KEY=" (secret/reveal (:upload-private-key keys)))
           (xml-key-lines xml-keks))
    (apply write-new! api
           "# Par da UPLOAD_PRIVATE_KEY do worker."
           (str "UPLOAD_PUBLIC_KEY=" (:upload-public-key keys))
           (concat (admin-key-lines) (xml-key-lines xml-keks)))
    [api worker]))
