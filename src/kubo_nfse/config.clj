(ns kubo-nfse.config
  "Lê resources/config.edn, resolve variáveis de ambiente e valida o resultado."
  (:require
   [clojure.edn :as edn]
   [clojure.java.io :as io]
   [clojure.string :as str]
   [kubo-nfse.platform.secret :as secret]
   [malli.core :as m]
   [malli.error :as me]))

(def ^:private NonBlank
  [:and :string [:fn {:error/message "não pode ser vazio"} (complement str/blank?)]])

(def Config
  [:map {:closed true}
   [:db [:map {:closed true}
         [:jdbc-url [:re {:error/message "deve começar com jdbc:postgresql:"} #"^jdbc:postgresql:"]]
         [:user NonBlank]
         [:password [:fn {:error/message "defina DB_PASSWORD"} secret/secret?]]]]
   [:admin [:map {:closed true}
            [:api-key [:maybe [:fn {:error/message "ADMIN_API_KEY precisa de pelo menos 32 caracteres"}
                               #(and (secret/secret? %) (<= 32 (count (secret/reveal %))))]]]]]
   [:certificates [:map {:closed true}
                   [:upload-public-key [:maybe NonBlank]]
                   [:upload-private-key [:maybe [:fn secret/secret?]]]
                   [:keks [:maybe [:fn secret/secret?]]]]]
   [:archive [:map {:closed true}
              [:keks [:maybe [:fn secret/secret?]]]
              [:store [:map {:closed true}
                       [:endpoint [:maybe [:re {:error/message "R2_ENDPOINT deve ser https://…, sem barra no fim"} #"^https://[^/]+$"]]]
                       [:access-key-id [:maybe NonBlank]]
                       [:secret-access-key [:maybe [:fn secret/secret?]]]
                       [:buckets [:map-of :string [:maybe [:re {:error/message "nome de bucket inválido"} #"^[a-z0-9][a-z0-9-]{1,61}[a-z0-9]$"]]]]]]]]
   [:webhooks [:map {:closed true}
               [:private-network-allowed? :boolean]]]
   [:http [:map {:closed true}
           [:host NonBlank]
           [:port [:int {:min 0 :max 65535}]]]]
   [:worker [:map {:closed true}
             [:id NonBlank]
             [:heartbeat-interval-ms [:int {:min 100}]]
             [:concurrency [:int {:min 1 :max 100}]]
             [:poll-interval-ms [:int {:min 10}]]
             [:lock-timeout-ms [:int {:min 100}]]]]])

(defn- lookup
  "Variável vazia conta como ausente."
  [env name]
  (let [v (get env name)]
    (when-not (str/blank? v) v)))

(defn- read-file [env name]
  (when-let [path (lookup env name)]
    (try
      (not-empty (str/trim (slurp path)))
      (catch java.io.IOException _
        (throw (ex-info (str "Não foi possível ler o arquivo de " name) {:variable name}))))))

(defn- readers [env]
  {'env        (fn [[name default]]
                 (or (lookup env name) default))
   'env-int    (fn [[name default]]
                 (if-let [v (lookup env name)]
                   (or (parse-long v)
                       (throw (ex-info (str name " deve ser um número inteiro") {:variable name})))
                   default))
   'env-flag   (fn [name]
                 (case (lookup env name)
                   (nil "false") false
                   "true"        true
                   (throw (ex-info (str name " deve ser true ou false") {:variable name}))))
   'env-secret (fn [name]
                 (some-> (or (lookup env name) (read-file env (str name "_FILE"))) secret/secret))})

(defn parse
  "Resolve o texto EDN contra o mapa `env`. A mensagem de erro nunca inclui valores."
  [text env]
  (let [config (edn/read-string {:readers (readers env)} text)]
    (when-let [explanation (m/explain Config config)]
      (let [errors (me/humanize explanation)]
        (throw (ex-info (str "Configuração inválida: " (pr-str errors)) {:errors errors}))))
    config))

(defn load-config []
  (parse (slurp (io/resource "config.edn")) (System/getenv)))
