(ns kubo-nfse.platform.http.error-response)

(defn build
  "Formato único de erro da API: {\"error\": {\"code\", \"message\", \"details\"?}}."
  ([status code message]
   (build status code message nil))
  ([status code message details]
   {:status status
    :body   {:error (cond-> {:code code :message message}
                      details (assoc :details details))}}))
