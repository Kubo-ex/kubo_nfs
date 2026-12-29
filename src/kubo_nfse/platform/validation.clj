(ns kubo-nfse.platform.validation
  (:require
   [malli.core :as m]
   [malli.error :as me]))

(def ^:private messages
  (assoc me/default-errors
         ::m/missing-key {:error/message "obrigatório"}
         ::m/extra-key   {:error/message "campo desconhecido"}))

(defn error
  "Devolve nil se `input` atende ao esquema, ou um erro com os problemas de cada campo."
  [schema input]
  (when-let [explanation (m/explain schema input)]
    {:code    :invalid-input
     :details (me/humanize explanation {:errors messages})}))
