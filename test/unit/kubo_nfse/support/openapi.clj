(ns kubo-nfse.support.openapi
  "Lê a especificação e confere valores contra ela. Cobre só as regras de JSON Schema que usamos."
  (:require
   [clojure.data.json :as json]
   [clojure.java.io :as io]
   [clojure.string :as str]))

(def spec (delay (json/read-str (slurp (io/resource "docs/openapi.json")))))

(defn resolve-ref [{:strs [$ref] :as node}]
  (if $ref
    (recur (get-in @spec (rest (str/split $ref #"/"))))
    node))

(defn- type-of [value]
  (cond (nil? value) "null" (map? value) "object" (sequential? value) "array" (string? value) "string"
        (boolean? value) "boolean" (integer? value) "integer" (number? value) "number"))

(defn problems
  "Diferenças entre `value` (JSON com chaves em texto) e o esquema, com o caminho de cada uma."
  ([schema value] (problems schema value []))
  ([schema value path]
   (let [{:strs [type enum properties required additionalProperties items oneOf pattern minLength maxLength]}
         (resolve-ref schema)
         types  (when type (set (if (string? type) [type] type)))
         actual (type-of value)]
     (cond
       oneOf
       (when-not (= 1 (count (filter #(empty? (problems % value path)) oneOf))) [[path "oneOf"]])

       (and types (not (types actual)) (not (and (types "number") (= "integer" actual))))
       [[path "type" actual]]

       (map? value)
       (concat (for [k required :when (not (contains? value k))] [(conj path k) "falta"])
               (mapcat (fn [[k v]]
                         (if-let [property (get properties k)]
                           (problems property v (conj path k))
                           (when (false? additionalProperties) [[(conj path k) "não documentado"]])))
                       value))

       (sequential? value)
       (mapcat #(problems items %1 (conj path %2)) value (range))

       (string? value)
       (when (or (and enum (not (some #{value} enum)))
                 (and pattern (not (re-find (re-pattern pattern) value)))
                 (< (count value) (or minLength 0))
                 (> (count value) (or maxLength Integer/MAX_VALUE)))
         [[path "valor" value]])))))

(defn- matches? [template path]
  (re-matches (re-pattern (str/replace template #"\{[^}]+\}" "[^/]+")) path))

(defn response-problems
  "Diferenças entre uma resposta real e a documentada. `body` é o JSON com chaves em texto."
  [method path status body]
  (let [operation (some (fn [[template operations]]
                          (when (matches? template (first (str/split path #"\?"))) (get operations (str/lower-case method))))
                        (get @spec "paths"))
        response  (resolve-ref (get-in operation ["responses" (str status)]))]
    (cond
      (nil? operation) [[method path "rota não documentada"]]
      (nil? response)  [[method path status "status não documentado"]]
      :else            (some-> (get-in response ["content" "application/json" "schema"])
                               (problems body)))))
