(ns kubo-nfse.modules.events.domain.events-domain-test
  (:require
   [clojure.test :refer [deftest is]]
   [kubo-nfse.modules.events.domain.signature :as signature]
   [kubo-nfse.modules.events.domain.webhook-url :as webhook-url]))

(deftest known-signature
  ;; printf '1767020400.{"a":"ção"}' | openssl dgst -sha256 -hmac 'whsec_teste'
  (is (= "v1=9dd3c4f1141221090aa945182ae14b88fbd362deecc3c2c140e20b96763600a9" (signature/sign "whsec_teste" "1767020400" "{\"a\":\"ção\"}"))))

(deftest accepted-urls
  (doseq [url ["https://exemplo.com.br" "https://exemplo.com.br:8443/a?b=c" "https://192.0.2.1/x"]]
    (is (webhook-url/valid? false url) url))
  (doseq [url [nil 1 "" "exemplo.com.br" "http://exemplo.com.br" "ftp://exemplo.com.br" "file:///etc/passwd" "https://"
               "https:exemplo" "https://usuario:senha@exemplo.com.br" "https://exemplo.com.br/#x" "https://exemplo.com.br/a b"
               "https://exemplo.com.br/\r\nX: y" "https://exemplo.com.br:99999" (str "https://exemplo.com.br/" (apply str (repeat 2000 "a")))]]
    (is (not (webhook-url/valid? false url)) (pr-str url)))
  (is (webhook-url/valid? true "http://localhost:4000/webhooks")))
