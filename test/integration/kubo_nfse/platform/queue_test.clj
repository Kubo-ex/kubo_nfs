(ns kubo-nfse.platform.queue-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing use-fixtures]]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.queue.claim :as claim]
   [kubo-nfse.platform.queue.enqueue :as enqueue]
   [kubo-nfse.platform.queue.execute-job :as execute-job]
   [kubo-nfse.platform.queue.finish :as finish]
   [kubo-nfse.platform.queue.rescue :as rescue]
   [kubo-nfse.platform.queue.runner :as runner]
   [kubo-nfse.support.database :as database :refer [*ds*]]
   [kubo-nfse.support.wait :as wait]
   [next.jdbc :as jdbc]))

(use-fixtures :each database/with-migrated-database)

(defn- enqueue! [job]
  (enqueue/enqueue! *ds* (merge {:kind "teste"} job)))

(defn- claim! [& {:as options}]
  (claim/claim! *ds* (merge {:queue "default" :kinds ["teste"] :worker-id "w1" :limit 10} options)))

(defn- job [id]
  (first (query/run! *ds* {:select [:* [[:> :run-at [:now]] :scheduled]] :from :jobs :where [:= :id id]})))

(defn- expire-locks! []
  (query/run! *ds* {:update :jobs :set {:locked-at [:raw "now() - interval '1 hour'"]}
                    :where  [:= :state "running"]}))

(defn- make-ready! []
  (query/run! *ds* {:update :jobs :set {:run-at [:now]}}))

(deftest payload-keeps-exact-decimals
  (enqueue! {:payload {:valor 1234.10M :itens [{:id 1}]}})
  (is (= {:valor 1234.10M :itens [{:id 1}]} (:payload (first (claim!))))))

(deftest enqueue-follows-the-transaction
  (is (thrown? Exception
               (jdbc/with-transaction [tx *ds*]
                 (enqueue/enqueue! tx {:kind "teste"})
                 (throw (Exception. "desfaz")))))
  (is (= [] (claim!))))

(deftest only-ready-jobs-of-known-kinds-are-claimed
  (enqueue! {:delay-ms 60000})
  (enqueue! {:kind "desconhecido"})
  (enqueue! {:queue "outra"})
  (is (= [] (claim!)))
  (is (= [] (claim! :kinds []))))

(deftest unique-key
  (let [id (enqueue! {:unique-key "captura:1"})]
    (is (nil? (enqueue! {:unique-key "captura:1"})) "pendente")
    (let [[claimed] (claim!)]
      (is (= id (:id claimed)))
      (is (nil? (enqueue! {:unique-key "captura:1"})) "em execução")
      (finish/succeed! *ds* claimed))
    (is (some? (enqueue! {:unique-key "captura:1"})) "concluído libera a chave")))

(deftest concurrent-workers-never-share-a-job
  (let [ids     (set (repeatedly 100 #(enqueue! {})))
        workers (doall (for [w (range 8)]
                         (future (loop [mine []]
                                   (let [jobs (claim! :worker-id (str "w" w) :limit 3)]
                                     (if (seq jobs) (recur (into mine (map :id jobs))) mine))))))
        claimed (mapcat deref workers)]
    (is (= 100 (count claimed)))
    (is (= ids (set claimed)))))

(deftest outcomes
  (testing "sucesso"
    (let [id (enqueue! {})]
      (execute-job/execute! *ds* (constantly {:ok {}}) (first (claim!)))
      (is (= "done" (:state (job id))))))
  (testing "erro agenda nova tentativa"
    (let [id (enqueue! {})]
      (execute-job/execute! *ds* (constantly {:error {:code :sefin-unavailable}}) (first (claim!)))
      (is (= ["available" 1 true ":sefin-unavailable"]
             ((juxt :state :attempts :scheduled :last-error) (job id))))))
  (testing "exceção agenda nova tentativa e a mensagem é limitada"
    (let [id (enqueue! {})]
      (execute-job/execute! *ds* (fn [_] (throw (Exception. (str/join (repeat 5000 "x"))))) (first (claim!)))
      (is (= "available" (:state (job id))))
      (is (= 1000 (count (:last-error (job id)))))))
  (testing "erro permanente encerra"
    (let [id (enqueue! {})]
      (execute-job/execute! *ds* (constantly {:error {:code :invalid :permanent? true}}) (first (claim!)))
      (is (= "dead" (:state (job id))))))
  (testing "resultado fora do contrato encerra"
    (let [id (enqueue! {})]
      (execute-job/execute! *ds* (constantly nil) (first (claim!)))
      (is (= "dead" (:state (job id)))))))

(deftest attempts-are-limited
  (let [id (enqueue! {:max-attempts 2})]
    (dotimes [_ 2]
      (make-ready!)
      (execute-job/execute! *ds* (constantly {:error {:code :falha}}) (first (claim!))))
    (is (= ["dead" 2] ((juxt :state :attempts) (job id))))))

(deftest abandoned-jobs-return-to-the-queue
  (let [id     (enqueue! {})
        [slow] (claim!)]
    (is (= [] (rescue/rescue-abandoned! *ds* 60000)) "ainda dentro do prazo")
    (expire-locks!)
    (is (= [id] (map :id (rescue/rescue-abandoned! *ds* 60000))))
    (let [[current] (claim!)]
      (is (= 2 (:attempts current)))
      (is (false? (finish/succeed! *ds* slow)) "o worker antigo, de mesmo nome, não encerra a nova tentativa")
      (is (= "running" (:state (job id))))
      (is (true? (finish/succeed! *ds* current))))))

(deftest abandoned-jobs-without-attempts-left-are-buried
  (let [id (enqueue! {:max-attempts 1})]
    (claim!)
    (expire-locks!)
    (rescue/rescue-abandoned! *ds* 60000)
    (is (= "dead" (:state (job id))))
    (is (some? (:finished-at (job id))))))

(defn- start-runner! [handler concurrency]
  (runner/start! *ds* {:queue "default" :handlers {"teste" handler} :worker-id "w1"
                       :concurrency concurrency :poll-interval-ms 20}))

(defn- states []
  (frequencies (map :state (query/run! *ds* {:select [:state] :from :jobs}))))

(deftest runner-respects-concurrency
  (dotimes [_ 20] (enqueue! {}))
  (let [active (atom 0)
        peak   (atom 0)
        runner (start-runner! (fn [_]
                                (swap! peak max (swap! active inc))
                                (Thread/sleep 20)
                                (swap! active dec)
                                {:ok {}})
                              3)]
    (try
      (is (wait/until #(= {"done" 20} (states))))
      (is (= 3 @peak))
      (finally (runner/stop! runner 5000)))))

(deftest stop-waits-for-running-jobs
  (enqueue! {})
  (let [started (promise)
        runner  (start-runner! (fn [_] (deliver started true) (Thread/sleep 300) {:ok {}}) 1)]
    (is (true? (deref started 5000 false)))
    (enqueue! {})
    (runner/stop! runner 5000)
    (is (= {"done" 1 "available" 1} (states)) "termina o atual e não começa outro")))

(deftest runner-survives-database-failures
  (query/run! *ds* {:alter-table :jobs :rename-table :jobs-fora})
  (let [runner (start-runner! (constantly {:ok {}}) 1)]
    (try
      (Thread/sleep 100)
      (query/run! *ds* {:alter-table :jobs-fora :rename-table :jobs})
      (enqueue! {})
      (is (wait/until #(= {"done" 1} (states))))
      (finally (runner/stop! runner 5000)))))
