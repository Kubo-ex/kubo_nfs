(ns kubo-nfse.modules.municipalities-test
  (:require
   [clojure.test :refer [deftest is testing use-fixtures]]
   [kubo-nfse.modules.municipalities.commands.remove-municipality :as remove-municipality]
   [kubo-nfse.modules.municipalities.commands.save-municipality :as save-municipality]
   [kubo-nfse.modules.municipalities.queries.list-municipalities :as list-municipalities]
   [kubo-nfse.support.database :as database :refer [*ds*]]))

(use-fixtures :each database/with-migrated-database)

(defn- save! [code name national-issuer]
  (save-municipality/execute {:ds *ds*} {:code code :municipality {:name name :national-issuer national-issuer}}))

(defn- codes [filters]
  (map :code (get-in (list-municipalities/execute {:ds *ds*} {:filters filters}) [:ok :municipalities])))

(deftest save-and-update
  (is (= ["SP" "São Paulo" true] ((juxt :state :name :national-issuer) (:ok (save! "3550308" " São Paulo " true)))))
  (is (= ["São Paulo" false] ((juxt :name :national-issuer) (:ok (save! "3550308" "São Paulo" false)))))
  (is (= ["3550308"] (codes {})) "não duplica")
  (doseq [[code municipality field] [["355030" {:name "X" :national-issuer true} :code]
                                     ["3450308" {:name "X" :national-issuer true} :code]
                                     ["35503081" {:name "X" :national-issuer true} :code]
                                     ["3550308" {:name " " :national-issuer true} :name]
                                     ["3550308" {:name "X"} :national-issuer]
                                     ["3550308" {:name "X" :national-issuer "sim"} :national-issuer]
                                     ["3550308" {:name "X" :national-issuer true :state "SP"} :state]]]
    (let [{:keys [error]} (save-municipality/execute {:ds *ds*} {:code code :municipality municipality})]
      (is (= [:invalid-input [field]] [(:code error) (keys (:details error))]) (pr-str code municipality)))))

(deftest filters
  (save! "3550308" "São Paulo" true)
  (save! "3509502" "Campinas" false)
  (save! "2927408" "Salvador" false)
  (is (= ["2927408" "3509502" "3550308"] (codes {})) "por estado e nome")
  (is (= ["3509502" "3550308"] (codes {:state "SP"})))
  (is (= ["2927408" "3509502"] (codes {:national-issuer "false"})))
  (is (= ["3550308"] (codes {:state "SP" :national-issuer "true"})))
  (is (= ["2927408"] (codes {:code "2927408"})))
  (is (= [] (codes {:code "3304557"})) "fora da lista")
  (doseq [invalid [{:state "sp"} {:state "XX"} {:state ["SP" "BA"]} {:national-issuer "1"} {:code "1"} {:uf "SP"}]]
    (is (= :invalid-input (get-in (list-municipalities/execute {:ds *ds*} {:filters invalid}) [:error :code])) (pr-str invalid))))

(deftest remove-from-the-list
  (save! "3550308" "São Paulo" true)
  (testing "só o informado"
    (save! "2927408" "Salvador" false)
    (is (= {:ok {:code "3550308"}} (remove-municipality/execute {:ds *ds*} {:code "3550308"})))
    (is (= ["2927408"] (codes {}))))
  (is (= {:error {:code :municipality-not-found}} (remove-municipality/execute {:ds *ds*} {:code "3550308"}))))
