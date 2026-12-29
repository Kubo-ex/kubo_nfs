(ns kubo-nfse.key-files-test
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [kubo-nfse.key-files :as key-files])
  (:import
   (java.nio.file Files LinkOption)
   (java.nio.file.attribute FileAttribute PosixFilePermissions)))

(deftest create
  (let [directory (.toFile (Files/createTempDirectory "kubo-env" (make-array FileAttribute 0)))
        api       (io/file directory ".env.api")
        worker    (io/file directory ".env.worker")]
    (try
      (key-files/create! directory)
      (is (re-find #"(?m)^ADMIN_API_KEY=kubo_nfse_.{43}$" (slurp api)))
      (is (not (re-find #"ADMIN" (slurp worker))))
      (is (not (re-find #"KEK|PRIVATE" (str/replace (slurp api) #"#.*" ""))) "a api só recebe a chave pública")
      (is (re-find #"(?m)^CERTIFICATE_KEKS=k\d{8}:" (slurp worker)))
      (doseq [^java.io.File file [api worker]]
        (is (= "rw-------" (PosixFilePermissions/toString
                            (Files/getPosixFilePermissions (.toPath file) (make-array LinkOption 0))))))
      (testing "a chave do administrador é acrescentada só onde falta"
        (let [complete (slurp api)]
          (is (nil? (key-files/add-admin-key! directory)))
          (is (= complete (slurp api)))
          (spit api "UPLOAD_PUBLIC_KEY=abc")
          (is (true? (key-files/add-admin-key! directory)))
          (is (re-find #"\AUPLOAD_PUBLIC_KEY=abc\n#.*\nADMIN_API_KEY=\S+\n\z" (slurp api)))))
      (let [before (slurp worker)]
        (io/delete-file api)
        (is (thrown-with-msg? Exception #"Já existe" (key-files/create! directory)))
        (is (= before (slurp worker)) "a chave mestra nunca é sobrescrita")
        (is (not (.exists api))))
      (finally
        (run! #(io/delete-file % true) [api worker directory])))))
