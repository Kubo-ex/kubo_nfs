(ns kubo-nfse.modules.issuance.domain.request-test
  (:require
   [clojure.test :refer [deftest is]]
   [kubo-nfse.modules.issuance.domain.request :as request]
   [kubo-nfse.platform.validation :as validation]
   [kubo-nfse.support.issuance :refer [full-request minimal-request]]))

(defn- details [request]
  (:details (validation/error request/Schema request)))

(deftest rejects-invalid-fields
  (doseq [[path values]
          {[:competence-date]             ["2026-02-30" "29/12/2026" nil 20261229]
           [:customer :document]          ["11111111111" "" nil 1]
           [:customer :name]              ["" "  " "a\u0000b" "\uD83D"]
           [:customer :phone]             ["123" "11 3333-4444" "1133334444\n" nil]
           [:service :national-tax-code]  ["1.01" "0101" "010101\n"]
           [:service :municipality-code]  ["355030" "3550308\n"]
           [:service :description]        [(apply str (repeat 2001 "a"))]
           [:amounts :service]            [0 -1 1.001M 1.5 "10" 10000000000000M nil 1E+400M]
           [:iss :rate]                   [5.01M -1 2.005M]
           [:iss :taxation]               ["export" nil]
           [:iss :withheld-by]            ["intermediary"]
           [:approximate-taxes]           [{} {:simples-percentage 1 :amounts {:federal 1 :state 1 :municipal 1}}]
           [:ibs-cbs :tax-situation]      ["0" "abc"]}
          value values]
    (is (some? (get-in (details (assoc-in full-request path value)) path)) (pr-str path value))))

(deftest rejects-what-we-cannot-issue-yet
  (doseq [field [:construction :event :real-estate :substitutes]]
    (is (= {field ["campo desconhecido"]} (details (assoc minimal-request field {}))))))
