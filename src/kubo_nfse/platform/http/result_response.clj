(ns kubo-nfse.platform.http.result-response
  (:require
   [clojure.string :as str]
   [kubo-nfse.platform.http.error-response :as error-response]))

(def ^:private common-errors
  {:invalid-input [422 "Há campos inválidos."]})

(defn build
  "Traduz o resultado de um comando ou consulta em resposta HTTP.
  `errors`: código do erro → [status mensagem]. Um código não previsto é falha nossa."
  [{:keys [ok error]} success-status errors]
  (if error
    (if-let [[status message] (get (merge common-errors errors) (:code error))]
      (error-response/build status (str/replace (name (:code error)) "-" "_") message (:details error))
      (throw (ex-info "Erro sem tradução para HTTP" {:code (:code error)})))
    {:status success-status :body ok}))
