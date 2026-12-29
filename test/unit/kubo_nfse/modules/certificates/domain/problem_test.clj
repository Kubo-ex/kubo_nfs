(ns kubo-nfse.modules.certificates.domain.problem-test
  (:require
   [clojure.test :refer [deftest is]]
   [kubo-nfse.modules.certificates.domain.holder :as holder]
   [kubo-nfse.modules.certificates.domain.problem :refer [problem]]
   [kubo-nfse.platform.crypto.pkcs12 :as pkcs12]
   [kubo-nfse.support.pfx :as pfx])
  (:import
   (java.time Duration Instant)))

(defn- certificate [options]
  (-> (pkcs12/read-pfx (pfx/create options) (.toCharArray ^String pfx/password)) :ok :chain first))

(deftest holder-document
  (is (= "12ABC34501DE35" (holder/document (certificate {:cnpj "12ABC34501DE35"}))))
  (is (= "52998224725" (holder/document (certificate {:cpf "52998224725"}))))
  (is (= "11222333000181" (holder/document (certificate {:name "EMPRESA ANTIGA:11222333000181"}))))
  (is (nil? (holder/document (certificate {:name "SEM DOCUMENTO"})))))

(deftest problems
  (let [company (certificate {:cnpj "12ABC34501DE35"})
        now     (Instant/now)]
    (is (nil? (problem "12ABC34501DE35" company now)))
    (is (nil? (problem "12ABC345000299" company now)) "filial com o certificado da matriz")
    (is (= :different-holder (problem "11222333000181" company now)))
    (is (= :different-holder (problem "52998224725" company now)))
    (is (= :different-holder (problem "52998224725" (certificate {:name "SEM DOCUMENTO"}) now)))
    (is (= :expired (problem "12ABC34501DE35" company (.plus now (Duration/ofDays 40)))))
    (is (= :not-yet-valid (problem "12ABC34501DE35" company (.minus now (Duration/ofDays 40)))))))
