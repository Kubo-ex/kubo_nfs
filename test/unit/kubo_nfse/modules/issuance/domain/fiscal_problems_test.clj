(ns kubo-nfse.modules.issuance.domain.fiscal-problems-test
  (:require
   [clojure.test :refer [are deftest is]]
   [kubo-nfse.modules.issuance.domain.fiscal-problems :refer [fiscal-problems]]
   [kubo-nfse.support.issuance :refer [customer full-request minimal-request taxpayer]]))

(deftest accepts-regular-requests
  (is (nil? (fiscal-problems taxpayer minimal-request)))
  (is (nil? (fiscal-problems taxpayer full-request))))

(deftest finds-problems
  (are [path taxpayer-changes request-changes]
       (= [path] (for [[field problems] (fiscal-problems (merge taxpayer taxpayer-changes)
                                                         (merge minimal-request request-changes))
                       inner (if (map? problems) (keys problems) [nil])]
                   (if inner [field inner] [field])))
    [:iss :rate] {} {:iss {:taxation "not_subject" :rate 2}}
    [:iss :rate] {:simples-nacional "mei"} {:iss {:taxation "taxable" :rate 2}}
    [:iss :rate] {:special-tax-regime "estimate"} {:iss {:taxation "taxable" :rate 2}}
    [:iss :rate] {:simples-nacional "me_epp"} {:simples-apuration "all_in_simples"
                                               :iss               {:taxation "taxable" :rate 2}}
    [:iss :rate] {:simples-nacional "me_epp"} {:simples-apuration "all_in_simples"
                                               :customer          customer
                                               :iss               {:taxation "taxable" :withheld-by "customer"}}
    [:iss :immunity] {} {:iss {:taxation "immune"}}
    [:iss :immunity] {} {:iss {:taxation "taxable" :immunity "books"}}
    [:iss :withheld-by] {} {:iss {:taxation "taxable" :withheld-by "customer"}}
    [:iss :withheld-by] {} {:customer customer :iss {:taxation "not_subject" :withheld-by "customer"}}
    [:simples-apuration] {:simples-nacional "me_epp"} {}
    [:simples-apuration] {:simples-nacional "mei"} {:simples-apuration "all_in_simples"}
    [:amounts :unconditional-discount] {} {:amounts {:service 10 :unconditional-discount 6 :conditional-discount 5}}
    [:approximate-taxes :simples-percentage] {} {:approximate-taxes {:simples-percentage 6}}
    [:ibs-cbs :operation-code] {} {:ibs-cbs {:tax-situation  "400" :tax-classification "400001"
                                             :operation-code "100301"}}
    [:ibs-cbs :tax-classification] {} {:ibs-cbs {:tax-situation "000" :tax-classification "200001"}}))
