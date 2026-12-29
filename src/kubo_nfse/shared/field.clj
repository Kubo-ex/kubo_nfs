(ns kubo-nfse.shared.field
  "Esquemas malli de campos usados por mais de um módulo, com mensagens para o integrador."
  (:require
   [clojure.string :as str]
   [kubo-nfse.shared.document :as document]))

(def ^:private forbidden-characters
  "Não existem em XML 1.0, nem escapados: controles, metades soltas de par substituto e não caracteres."
  #"[\x00-\x08\x0B\x0C\x0E-\x1F\uFFFE\uFFFF]|\p{Cs}")

(defn text [max-length]
  [:fn {:error/message (str "texto de 1 a " max-length " caracteres, sem caracteres de controle")}
   #(and (string? %)
         (not (str/blank? %))
         (<= (count %) max-length)
         (not (re-find forbidden-characters %)))])

(defn one-of [& values]
  (into [:enum {:error/message (str "use um destes valores: " (str/join ", " values))}] values))

(defn digits [length]
  [:fn {:error/message (str length " dígitos")}
   #(and (string? %) (= length (count %)) (re-matches #"[0-9]+" %))])

(def cpf-or-cnpj
  [:fn {:error/message "CPF ou CNPJ inválido"}
   #(and (string? %) (document/kind (document/normalize %)))])

(def municipality-code
  [:fn {:error/message "código IBGE com 7 dígitos"}
   #(and (string? %) (re-matches #"[0-9]{7}" %))])
