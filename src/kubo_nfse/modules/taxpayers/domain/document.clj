(ns kubo-nfse.modules.taxpayers.domain.document
  "CPF e CNPJ, inclusive o CNPJ alfanumérico (NT009)."
  (:require
   [clojure.string :as str]))

(defn normalize
  "Remove a pontuação e passa letras para maiúsculas."
  [text]
  (str/upper-case (str/replace text #"[.\-/\s]" "")))

(defn- check-digit
  "Módulo 11. Cada caractere vale seu código ASCII menos 48, regra que cobre dígitos e letras."
  [characters weights]
  (let [remainder (mod (reduce + (map #(* (- (int %1) 48) %2) characters weights)) 11)]
    (if (< remainder 2) 0 (- 11 remainder))))

(defn- valid-digits? [document size first-weights second-weights]
  (let [base   (subs document 0 size)
        first  (check-digit base first-weights)
        second (check-digit (str base first) second-weights)]
    (= document (str base first second))))

(def ^:private cnpj-weights [6 5 4 3 2 9 8 7 6 5 4 3 2])

(defn kind
  "\"cpf\" ou \"cnpj\" para um documento normalizado e válido; nil caso contrário."
  [document]
  (cond
    (or (empty? document) (apply = document))
    nil

    (re-matches #"[0-9]{11}" document)
    (when (valid-digits? document 9 (range 10 1 -1) (range 11 1 -1)) "cpf")

    (re-matches #"[0-9A-Z]{12}[0-9]{2}" document)
    (when (valid-digits? document 12 (rest cnpj-weights) cnpj-weights) "cnpj")))
