(ns kubo-nfse.platform.secret
  "Embrulha valores sensíveis para que não vazem em logs, exceções ou no REPL."
  (:require
   [clojure.pprint :as pprint]))

(deftype Secret [value]
  Object
  (toString [_] "[redacted]"))

(defmethod print-method Secret [_ ^java.io.Writer w]
  (.write w "[redacted]"))

(defmethod print-dup Secret [_ ^java.io.Writer w]
  (.write w "[redacted]"))

(defmethod pprint/simple-dispatch Secret [_]
  (pr "[redacted]"))

(defn secret [value]
  (->Secret value))

(defn secret? [x]
  (instance? Secret x))

(defn reveal
  "Devolve o valor em claro. Chame só no ponto de uso."
  [^Secret s]
  (.-value s))
