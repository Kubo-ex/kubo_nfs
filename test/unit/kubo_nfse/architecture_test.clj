(ns kubo-nfse.architecture-test
  "Verifica as regras do ADR-0011. Mudar uma regra aqui exige mudar o ADR."
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]))

(def ^:private known-layers
  #{:domain :db :commands :queries :routes :jobs})

(defn- locate
  "kubo-nfse.modules.issuance.commands.x => {:area :modules :unit \"issuance\" :layer :commands}"
  [ns-name]
  (let [[root area unit layer] (str/split (str ns-name) #"\.")]
    (when (= "kubo-nfse" root)
      (case area
        "modules"      {:area :modules :unit unit :layer (keyword layer)}
        "integrations" {:area :integrations :unit unit}
        "platform"     {:area :platform}
        "shared"       {:area :shared}
        {:area :root}))))

(defn- allowed? [from to]
  (let [same-unit? (= (:unit from) (:unit to))
        own        (fn [& layers]
                     (and (= :modules (:area to)) same-unit? (contains? (set layers) (:layer to))))
        platform?  (= :platform (:area to))
        shared?    (= :shared (:area to))]
    (case (:area from)
      :root         true
      :shared       (= :shared (:area to))
      :platform     platform?
      :integrations (or platform? shared? (and (= :integrations (:area to)) same-unit?))
      :modules
      (case (:layer from)
        :domain              (or shared? (own :domain))
        :db                  (or platform? shared? (own :domain :db))
        (:commands :queries) (or platform?
                                 shared?
                                 (= :integrations (:area to))
                                 (own :domain :db)
                                 (and (= :modules (:area to)) (= :queries (:layer to))))
        (:routes :jobs)      (or platform? (own :commands :queries))
        false))))

(def ^:private io-libraries
  "Bibliotecas de I/O que o código puro (domínio e `shared`) não pode usar."
  #"^(next\.jdbc|honey\.sql|migratus|ring|reitit|clojure\.java|clojure\.tools\.logging).*")

(defn- violation [from to]
  (let [source (locate from)
        target (locate to)]
    (cond
      (and target (not (allowed? source target)))
      (str from " não pode usar " to)

      (and (or (= :domain (:layer source)) (= :shared (:area source))) (re-matches io-libraries (str to)))
      (str from " é puro e não pode usar " to))))

(defn- dependencies [ns-form]
  (for [clause ns-form
        :when  (and (seq? clause) (#{:require :use} (first clause)))
        spec   (rest clause)]
    (if (coll? spec) (first spec) spec)))

(def ^:private ns-forms
  (for [file (file-seq (io/file "src"))
        :when (str/ends-with? (str file) ".clj")]
    (with-open [reader (java.io.PushbackReader. (io/reader file))]
      (read reader))))

(deftest layers-respect-allowed-dependencies
  (is (seq ns-forms))
  (is (= [] (for [form  ns-forms
                  to    (dependencies form)
                  :let  [message (violation (second form) to)]
                  :when message]
              message))))

(deftest modules-only-have-known-layers
  (is (= [] (for [form  ns-forms
                  :let  [{:keys [area layer]} (locate (second form))]
                  :when (and (= :modules area) (not (known-layers layer)))]
              (second form)))))

(deftest commands-and-queries-only-expose-execute
  (doseq [form  ns-forms
          :let  [ns-name (second form)]
          :when (#{:commands :queries} (:layer (locate ns-name)))]
    (require ns-name)
    (is (= '#{execute} (set (keys (ns-publics ns-name)))) (str ns-name))))

(deftest the-checker-detects-violations
  (testing "proibido"
    (doseq [[from to]
            '[[kubo-nfse.modules.a.domain.x kubo-nfse.platform.db.query]
              [kubo-nfse.modules.a.domain.x next.jdbc]
              [kubo-nfse.modules.a.domain.x kubo-nfse.modules.b.domain.x]
              [kubo-nfse.modules.a.commands.x kubo-nfse.modules.a.commands.y]
              [kubo-nfse.modules.a.commands.x kubo-nfse.modules.b.db.y]
              [kubo-nfse.modules.a.queries.x kubo-nfse.modules.a.commands.y]
              [kubo-nfse.modules.a.routes kubo-nfse.modules.a.db.y]
              [kubo-nfse.modules.a.routes kubo-nfse.modules.b.commands.y]
              [kubo-nfse.integrations.sefin.x kubo-nfse.integrations.adn.y]
              [kubo-nfse.platform.db.query kubo-nfse.modules.a.queries.y]
              [kubo-nfse.platform.db.query kubo-nfse.config]
              [kubo-nfse.platform.db.query kubo-nfse.shared.x]
              [kubo-nfse.shared.x kubo-nfse.platform.db.query]
              [kubo-nfse.shared.x next.jdbc]]]
      (is (some? (violation from to)) (str from " -> " to))))
  (testing "permitido"
    (doseq [[from to]
            '[[kubo-nfse.modules.a.commands.x kubo-nfse.modules.a.domain.y]
              [kubo-nfse.modules.a.commands.x kubo-nfse.modules.b.queries.y]
              [kubo-nfse.modules.a.commands.x kubo-nfse.integrations.sefin.y]
              [kubo-nfse.modules.a.jobs kubo-nfse.modules.a.commands.y]
              [kubo-nfse.modules.a.domain.x clojure.string]
              [kubo-nfse.modules.a.domain.x kubo-nfse.shared.y]
              [kubo-nfse.system kubo-nfse.modules.a.routes]]]
      (is (nil? (violation from to)) (str from " -> " to)))))
