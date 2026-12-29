(ns kubo-nfse.platform.outbox-test
  (:require
   [clojure.test :refer [deftest is use-fixtures]]
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.outbox.record :as record]
   [kubo-nfse.platform.queue.enqueue :as enqueue]
   [kubo-nfse.support.database :as database :refer [*ds*]]
   [next.jdbc :as jdbc]))

(use-fixtures :each database/with-migrated-database)

(defn- create-client! []
  (let [id (random-uuid)]
    (query/run! *ds* {:insert-into :api-clients
                      :values      [{:id id :name "Teste" :api-key-hash (.getBytes (str id))}]})
    id))

(defn- event [client n]
  {:api-client-id client :type "issuance.authorized" :payload {:n n}})

(defn- recorded []
  (map (comp :n jsonb/decode :payload)
       (query/run! *ds* {:select [:payload] :from :outbox-events :order-by [:id]})))

(deftest event-and-state-change-are-atomic
  (let [client (create-client!)
        change (fn [fail?]
                 (jdbc/with-transaction [tx *ds*]
                   (enqueue/enqueue! tx {:kind "mudança"})
                   (record/record! tx (event client 1))
                   (if fail? (throw (Exception. "desfaz")) :confirmado)))
        jobs   #(map :kind (query/run! *ds* {:select [:kind] :from :jobs :order-by [:id]}))]
    (is (thrown? Exception (change true)))
    (is (= [[] []] [(jobs) (recorded)]) "nenhum dos dois")
    (is (= :confirmado (change false)))
    (is (= [["mudança" "deliver_event"] [1]] [(jobs) (recorded)]) "os dois, e a entrega")))

(deftest refuses-to-record-outside-a-transaction
  (let [client (create-client!)]
    (is (thrown? IllegalStateException (record/record! *ds* (event client 1))))
    (with-open [connection (jdbc/get-connection *ds*)]
      (is (thrown? IllegalStateException (record/record! connection (event client 1)))))
    (is (= [] (recorded)))))

(deftest events-of-a-client-become-visible-in-order
  (let [client  (create-client!)
        first?  (promise)
        release (promise)
        slow    (future (jdbc/with-transaction [tx *ds*]
                          (record/record! tx (event client 1))
                          (deliver first? true)
                          @release))
        _       @first?
        fast    (future (jdbc/with-transaction [tx *ds*]
                          (record/record! tx (event client 2))))]
    (is (= :waiting (deref fast 200 :waiting)) "espera a transação anterior do mesmo cliente")
    (is (= [] (recorded)))
    (let [other (create-client!)]
      (is (uuid? (deref (future (jdbc/with-transaction [tx *ds*]
                                  (record/record! tx (event other 3))))
                        5000 nil))
          "outro cliente não espera"))
    (deliver release true)
    @slow
    @fast
    (is (= [1 2] (filter #{1 2} (recorded))))))
