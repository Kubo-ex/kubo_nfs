(ns kubo-nfse.platform.queue.backoff-test
  (:require
   [clojure.test :refer [deftest is]]
   [kubo-nfse.platform.queue.backoff :as backoff]))

(deftest delay-grows-up-to-one-hour
  (is (= [5000 10000 20000 40000] (map #(backoff/delay-ms % 0) [1 2 3 4])))
  (is (= 3600000 (backoff/delay-ms 20 0) (backoff/delay-ms 1000 0))))

(deftest jitter-adds-up-to-twenty-percent
  (is (= 5500 (backoff/delay-ms 1 0.5)))
  (is (= 6000 (backoff/delay-ms 1 1))))
