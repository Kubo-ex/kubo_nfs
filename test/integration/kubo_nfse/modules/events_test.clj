(ns kubo-nfse.modules.events-test
  (:require
   [clojure.data.json :as json]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing use-fixtures]]
   [kubo-nfse.modules.api-clients.commands.disable-client :as disable-client]
   [kubo-nfse.modules.api-clients.commands.register-client :as register-client]
   [kubo-nfse.modules.events.commands.configure-webhook :as configure-webhook]
   [kubo-nfse.modules.events.commands.deliver-event :as deliver-event]
   [kubo-nfse.modules.events.commands.remove-webhook :as remove-webhook]
   [kubo-nfse.modules.events.commands.rotate-webhook-secret :as rotate-webhook-secret]
   [kubo-nfse.modules.events.domain.signature :as signature]
   [kubo-nfse.modules.events.queries.get-webhook :as get-webhook]
   [kubo-nfse.modules.events.queries.list-events :as list-events]
   [kubo-nfse.platform.db.query :as query]
   [kubo-nfse.platform.outbox.record :refer [record!]]
   [kubo-nfse.platform.queue.backoff :as backoff]
   [kubo-nfse.platform.secret :as secret]
   [kubo-nfse.support.custody :as custody]
   [kubo-nfse.support.database :as database :refer [*ds*]]
   [kubo-nfse.support.openapi :as openapi]
   [kubo-nfse.support.receiver :refer [with-receiver]]
   [next.jdbc :as jdbc]))

(use-fixtures :each database/with-migrated-database)

(defn- deps []
  (assoc (custody/deps *ds*) :private-network-allowed? true))

(defn- create-client! []
  {:api-client-id (get-in (register-client/execute {:ds *ds*} {:name "Teste"}) [:ok :id])})

(defn- record-event! [{:keys [api-client-id]} n]
  (jdbc/with-transaction [tx *ds*]
    (record! tx {:api-client-id api-client-id :type "issuance.authorized" :payload {:issuance_id "ção" :n n}})))

(defn- configure! [client port]
  (:ok (configure-webhook/execute (deps) (assoc client :webhook {:url (str "http://127.0.0.1:" port "/w")}))))

(defn- deliver! [id]
  (deliver-event/execute (deps) {:event-id id}))

(defn- signed-with? [secret {:keys [headers body]}]
  (= (headers "Kubo-signature") (signature/sign (secret/reveal secret) (headers "Kubo-timestamp") body)))

(deftest signed-delivery
  (with-receiver {}
    (fn [port requests]
      (let [client           (create-client!)
            {:keys [secret]} (configure! client port)
            id               (record-event! client 1)]
        (is (= {:ok {:id id}} (deliver! id)))
        (let [[{:keys [headers body] :as request}] @requests
              event (json/read-str body)]
          (is (signed-with? secret request))
          (is (= [(str id) (str id)] [(headers "Kubo-event-id") (event "id")]))
          (is (= {"issuance_id" "ção" "n" 1} (event "data")))
          (is (empty? (openapi/problems {"$ref" "#/components/schemas/Event"} event)))
          (is (> 60 (abs (- (quot (System/currentTimeMillis) 1000) (parse-long (headers "Kubo-timestamp")))))))
        (testing "já entregue não é reenviado"
          (deliver! id)
          (is (= 1 (count @requests))))
        (testing "mudar o endereço mantém o segredo"
          (is (= [:url] (keys (configure! client port))))
          (deliver! (record-event! client 2))
          (is (signed-with? secret (last @requests))))
        (testing "o segredo trocado vale na próxima entrega"
          (let [new-secret (get-in (rotate-webhook-secret/execute (deps) client) [:ok :secret])]
            (deliver! (record-event! client 3))
            (is (signed-with? new-secret (last @requests)))
            (is (not (signed-with? secret (last @requests))))))
        (is (not (str/includes? (pr-str (query/run! *ds* {:select [:*] :from :webhooks})) (secret/reveal secret))))))))

(deftest failed-delivery-is-tried-again
  (let [status (atom 500)]
    (with-receiver {:respond (fn [_] {:status @status})}
      (fn [port requests]
        (let [client (create-client!)
              _      (configure! client port)
              id     (record-event! client 1)
              shown  #(:ok (get-webhook/execute (deps) client))]
          (is (= {:error {:code :http-500}} (deliver! id)))
          (is (= ["http_500" nil] ((juxt :last-failure :last-delivered-at) (shown))))
          (reset! status 200)
          (is (:ok (deliver! id)))
          (is (some? (:last-delivered-at (shown))))
          (is (= 2 (count @requests)))
          (is (apply = (map :body @requests)) "o mesmo evento"))))))

(deftest retries-cover-a-day
  (record-event! (create-client!) 1)
  (let [[{:keys [max-attempts queue]}] (query/run! *ds* {:select [:max-attempts :queue] :from :jobs})
        hours #(/ (reduce + (map (fn [attempt] (backoff/delay-ms attempt %)) (range 1 max-attempts))) 3600000.0)]
    (is (= "webhooks" queue) "fora da fila das emissões")
    (is (< 22 (hours 0) (hours 1) 28))))

(deftest nothing-to-deliver
  (with-receiver {}
    (fn [port requests]
      (let [client (create-client!)
            before (record-event! client 1)]
        (is (:ok (deliver! before)) "sem webhook")
        (configure! client port)
        (let [removed (record-event! client 2)]
          (remove-webhook/execute (deps) client)
          (is (:ok (deliver! removed)))
          (is (= {:error {:code :webhook-not-found}} (remove-webhook/execute (deps) client))))
        (configure! client port)
        (let [id (record-event! client 3)]
          (disable-client/execute {:ds *ds*} client)
          (is (:ok (deliver! id)) "cliente bloqueado"))
        (is (= [] @requests))))))

(deftest internal-network-is-refused-by-default
  (with-receiver {}
    (fn [port requests]
      (let [client (create-client!)
            strict (dissoc (deps) :private-network-allowed?)
            _      (configure-webhook/execute (deps) (assoc client :webhook {:url (str "http://127.0.0.1:" port)}))
            id     (record-event! client 1)]
        (is (= {:error {:code :address-not-allowed}} (deliver-event/execute strict {:event-id id})))
        (is (= [] @requests))
        (is (= :invalid-input (get-in (configure-webhook/execute strict (assoc client :webhook {:url "http://exemplo.com.br"}))
                                      [:error :code])))))))

(deftest simultaneous-configuration-has-one-secret
  (let [client  (create-client!)
        results (->> (repeatedly 8 #(future (configure! client 1))) doall (map deref))]
    (is (= 1 (count (keep :secret results))))))

(deftest feed
  (let [client (create-client!)
        other  (create-client!)
        page   (fn [client & {:as page}] (:ok (list-events/execute (deps) (assoc client :page (or page {})))))
        ns     (fn [result] (map (comp :n :data) (:events result)))]
    (is (= {:events [] :next-cursor "0" :has-more false} (page client)))
    (doseq [n (range 1 6)] (record-event! client n) (record-event! other (* 10 n)))
    (let [first-page  (page client :limit "2")
          second-page (page client :limit "3" :after (:next-cursor first-page))
          third-page  (page client :after (:next-cursor second-page))]
      (is (= [[1 2] true] [(ns first-page) (:has-more first-page)]))
      (is (= [[3 4 5] false] [(ns second-page) (:has-more second-page)]))
      (is (= [[] (:next-cursor second-page)] [(ns third-page) (:next-cursor third-page)])))
    (is (= [10 20 30 40 50] (ns (page other))) "cada cliente vê só os seus")
    (doseq [invalid [{:limit "0"} {:limit "101"} {:limit "x"} {:after "-1"} {:after "1;drop"} {:after (apply str (repeat 19 "9"))} {:outro "1"}]]
      (is (= :invalid-input (get-in (list-events/execute (deps) (assoc client :page invalid)) [:error :code])) (pr-str invalid)))))
