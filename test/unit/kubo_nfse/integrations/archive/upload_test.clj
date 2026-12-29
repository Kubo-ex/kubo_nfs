(ns kubo-nfse.integrations.archive.upload-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [kubo-nfse.integrations.archive.fetch :refer [fetch]]
   [kubo-nfse.integrations.archive.object-store :as object-store]
   [kubo-nfse.integrations.archive.upload :refer [upload!]]
   [kubo-nfse.platform.crypto.sha256 :as sha256]
   [kubo-nfse.support.fake-r2 :as fake-r2 :refer [with-r2]]))

(def ^:private xml
  (let [content (.getBytes "conteúdo cifrado")]
    {:environment "homologation" :content content :object-hash (sha256/hex content)}))

(def ^:private path
  (let [hash (:object-hash xml)]
    (str "/teste-homologation/xml/" (subs hash 0 2) "/" (subs hash 2 4) "/" hash ".xml.gz.enc")))

(defn- code [result]
  (get-in result [:error :code]))

(deftest upload-and-read-back
  (with-r2
    (fn [{:keys [store objects requests]}]
      (is (= :object-missing (code (fetch store xml))))
      (is (= (seq (:content xml)) (seq (:ok (upload! store xml)))))
      (is (= [path] (keys @objects)))
      (is (= ["GET" "PUT" "GET"] (map :method @requests)))
      (testing "repetir não sobrescreve"
        (is (:ok (upload! store xml))))
      (testing "cada ambiente tem o seu bucket"
        (is (= :object-missing (code (fetch store (assoc xml :environment "production")))))))))

(deftest wrong-content-is-never-accepted
  (with-r2
    (fn [{:keys [store objects]}]
      (swap! objects assoc path (.getBytes "outro conteúdo"))
      (is (= :object-corrupted (code (upload! store xml)))))))

(deftest unavailable
  (with-r2
    (fn [{:keys [store override objects]}]
      (doseq [status [301 400 403 429 500 503]]
        (reset! override (constantly {:status status}))
        (is (= [:archive-unavailable :archive-unavailable] (map code [(upload! store xml) (fetch store xml)])) status))
      (testing "gravou, mas a leitura falhou"
        (reset! override (fn [{:keys [method]} respond!] (if (= "GET" method) {:status 500} (respond!))))
        (is (= :archive-unavailable (code (upload! store xml))))
        (is (= 1 (count @objects))))
      (testing "sem resposta no prazo"
        (reset! override (fn [_ _] (Thread/sleep 3000) {:status 200}))
        (is (= :archive-unavailable (code (fetch store xml)))))))
  (is (= :archive-unavailable (code (fetch (object-store/create (fake-r2/config 1)) xml))) "conexão recusada")
  (is (= :archive-unavailable (code (fetch nil xml))) "sem R2"))

(deftest configuration
  (let [config (fake-r2/config 1)]
    (is (nil? (object-store/create nil)))
    (is (nil? (object-store/create {:endpoint nil :buckets {"homologation" nil "production" nil}})))
    (is (thrown-with-msg? Exception #"Falta: R2_BUCKET_PRODUCTION, R2_ENDPOINT$"
                          (object-store/create (-> config (dissoc :endpoint) (assoc-in [:buckets "production"] nil)))))))
