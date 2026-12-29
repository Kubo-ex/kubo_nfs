(ns kubo-nfse.modules.taxpayers.domain.document-test
  "Documentos fictícios, com dígitos verificadores válidos."
  (:require
   [clojure.test :refer [deftest is]]
   [kubo-nfse.modules.taxpayers.domain.document :as document]))

(deftest normalize
  (is (= "12ABC34501DE35" (document/normalize " 12.abc.345/01de-35 ")))
  (is (= "52998224725" (document/normalize "529.982.247-25"))))

(deftest valid-documents
  (is (= "cpf" (document/kind "52998224725")))
  (is (= "cnpj" (document/kind "11222333000181")))
  (is (= "cnpj" (document/kind "12ABC34501DE35")) "exemplo alfanumérico divulgado pela Receita"))

(deftest invalid-documents
  (doseq [document ["" "1" "52998224724" "11222333000182" "12ABC34501DE36"
                    "11111111111" "00000000000000" "5299822472A" "12ABC34501DEA5"]]
    (is (nil? (document/kind document)) document)))
