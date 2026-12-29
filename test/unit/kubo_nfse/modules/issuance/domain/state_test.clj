(ns kubo-nfse.modules.issuance.domain.state-test
  (:require
   [clojure.test :refer [deftest is]]
   [kubo-nfse.modules.issuance.domain.state :as state]))

(deftest transition
  (is (= :signed (state/transition :received :signed)))
  (doseq [[from to] [[:received :authorized] [:rejected :sent] [:canceled :authorized] [:failed :sent] [nil :sent]]]
    (is (thrown? clojure.lang.ExceptionInfo (state/transition from to)) (str from " -> " to))))
