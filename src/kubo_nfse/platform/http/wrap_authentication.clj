(ns kubo-nfse.platform.http.wrap-authentication
  (:require
   [kubo-nfse.platform.http.error-response :as error-response]))

(defn- bearer-token [request]
  (some->> (get-in request [:headers "authorization"])
           (re-matches #"(?i)bearer +(\S+)")
           second))

(defn wrap-authentication
  "Exige uma chave válida e junta à requisição o que a autenticação descobriu.
  `authenticate`: função da chave que devolve o resultado de uma consulta."
  [handler authenticate]
  (fn [request]
    (if-let [identity (some-> (bearer-token request) authenticate :ok)]
      (handler (merge request identity))
      (assoc (error-response/build 401 "unauthenticated" "Chave de API ausente ou inválida.")
             :headers {"WWW-Authenticate" "Bearer"}))))
