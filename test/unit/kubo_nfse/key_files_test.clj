(ns kubo-nfse.key-files-test
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [kubo-nfse.key-files :as key-files])
  (:import
   (java.nio.file Files LinkOption)
   (java.nio.file.attribute FileAttribute PosixFilePermissions)))

(defn- xml-keks [file]
  (second (re-find #"(?m)^XML_KEKS=(\S+)$" (slurp file))))

(deftest create
  (let [directory (.toFile (Files/createTempDirectory "kubo-env" (make-array FileAttribute 0)))
        api       (io/file directory ".env.api")
        worker    (io/file directory ".env.worker")]
    (try
      (key-files/create! directory)
      (is (re-find #"(?m)^ADMIN_API_KEY=kubo_nfse_.{43}$" (slurp api)))
      (is (not (re-find #"ADMIN" (slurp worker))))
      (is (not (re-find #"CERTIFICATE_KEKS|PRIVATE" (str/replace (slurp api) #"#.*" ""))) "a api só recebe a chave pública")
      (is (re-find #"(?m)^CERTIFICATE_KEKS=k\d{8}:" (slurp worker)))
      (doseq [^java.io.File file [api worker]]
        (is (= "rw-------" (PosixFilePermissions/toString
                            (Files/getPosixFilePermissions (.toPath file) (make-array LinkOption 0))))))
      (is (= 1 (count (set (map xml-keks [api worker])))) "a mesma chave dos XMLs nos dois")
      (is (not= (xml-keks worker) (second (re-find #"(?m)^CERTIFICATE_KEKS=(\S+)$" (slurp worker)))))
      (testing "as chaves novas são acrescentadas só onde faltam"
        (let [complete [(slurp api) (slurp worker)]
              key      (xml-keks worker)]
          (is (= [] (key-files/add-missing-keys! directory)))
          (is (= complete [(slurp api) (slurp worker)]))
          (spit api "UPLOAD_PUBLIC_KEY=abc")
          (is (= ["ADMIN_API_KEY em .env.api" "XML_KEKS em .env.api"] (key-files/add-missing-keys! directory)))
          (is (re-find #"\AUPLOAD_PUBLIC_KEY=abc\n#.*\nADMIN_API_KEY=\S+\n#.*\nXML_KEKS=\S+\n\z" (slurp api)))
          (is (= [key (second complete)] [(xml-keks api) (slurp worker)]) "copia a que já existe")
          (spit api "XML_KEKS=k9:outra\nADMIN_API_KEY=x")
          (is (thrown-with-msg? Exception #"está diferente" (key-files/add-missing-keys! directory)))
          (spit api "ADMIN_API_KEY=x")
          (spit worker "CERTIFICATE_KEKS=k1:abc")
          (is (= 2 (count (key-files/add-missing-keys! directory))))
          (is (= (xml-keks api) (xml-keks worker)))
          (is (str/starts-with? (slurp worker) "CERTIFICATE_KEKS=k1:abc\n"))))
      (let [before (slurp worker)]
        (io/delete-file api)
        (is (thrown-with-msg? Exception #"Já existe" (key-files/create! directory)))
        (is (= before (slurp worker)) "a chave mestra nunca é sobrescrita")
        (is (not (.exists api))))
      (finally
        (run! #(io/delete-file % true) [api worker directory])))))
