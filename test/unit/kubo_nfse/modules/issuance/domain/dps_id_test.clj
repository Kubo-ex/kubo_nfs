(ns kubo-nfse.modules.issuance.domain.dps-id-test
  (:require
   [clojure.test :refer [deftest is]]
   [kubo-nfse.modules.issuance.domain.dps-id :as dps-id]))

(deftest build
  (is (= "DPS3550308212ABC34501DE3500001000000000000042"
         (dps-id/build {:municipality-code "3550308" :document "12ABC34501DE35" :document-type "cnpj"}
                       {:series 1 :number 42})))
  (is (= "DPS3550308100052998224725" (subs (dps-id/build {:municipality-code "3550308" :document "52998224725"
                                                          :document-type     "cpf"}
                                                         {:series 1 :number 42}) 0 25)))
  (is (thrown? clojure.lang.ExceptionInfo
               (dps-id/build {:municipality-code "3550308" :document "52998224725" :document-type "cpf"}
                             {:series 100000 :number 1}))))
