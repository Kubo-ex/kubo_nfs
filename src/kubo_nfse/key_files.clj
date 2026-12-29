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

(defn add-admin-key!
  "Acrescenta a chave do administrador a um .env.api que ainda não a tem, sem mudar o resto.
  Devolve se acrescentou."
  [directory]
  (let [file (io/file directory ".env.api")
        text (slurp file)]
    (when-not (re-find #"(?m)^ADMIN_API_KEY=" text)
      (spit file (str (when-not (str/ends-with? text "\n") "\n") (str/join "\n" (admin-key-lines)) "\n") :append true)
      true)))

(defn create!
  "Escreve .env.api e .env.worker em `directory`. Recusa se algum já existir: perder a chave mestra
  inutiliza os certificados guardados."
  [directory]
  (let [api    (io/file directory ".env.api")
        worker (io/file directory ".env.worker")
        keys   (custody-keys/generate (str "k" (str/replace (str (LocalDate/now)) "-" "")))]
    (doseq [^java.io.File file [api worker] :when (.exists file)]
      (throw (ex-info (str "Já existe: " file ". Nada foi alterado.") {})))
    (write-new! worker
                "# Só o worker recebe este arquivo. Guarde uma cópia fora do servidor."
                (str "CERTIFICATE_KEKS=" (secret/reveal (:keks keys)))
                (str "UPLOAD_PRIVATE_KEY=" (secret/reveal (:upload-private-key keys))))
    (apply write-new! api
           "# Par da UPLOAD_PRIVATE_KEY do worker."
           (str "UPLOAD_PUBLIC_KEY=" (:upload-public-key keys))
           (admin-key-lines))
    [api worker]))
