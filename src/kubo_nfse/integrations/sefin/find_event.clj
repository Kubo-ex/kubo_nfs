(ns kubo-nfse.integrations.sefin.find-event
  (:require
   [kubo-nfse.integrations.sefin.payload :as payload]
   [kubo-nfse.integrations.sefin.request :refer [request!]]))

(defn- event-xml
  "O Swagger descreve um evento; há relato de resposta com uma lista."
  [body]
  (payload/decode (or (:eventoxmlgzipb64 body)
                      (:arquivoxml (first (:eventos body))))))

(defn find-event
  "Primeiro evento deste tipo na nota: {:ok xml}, {:ok nil} se a Sefin afirma que não há, ou
  {:error {:code :unavailable}}."
  [endpoints {:keys [environment certificate access-key event-code]}]
  (let [{:keys [status body]} (request! endpoints {:environment environment
                                                   :certificate certificate
                                                   :method      "GET"
                                                   :path        (str "/nfse/" access-key "/eventos/" event-code "/1")})
        xml (when (= 200 status) (event-xml body))]
    (cond
      xml                                                   {:ok xml}
      (and (= 404 status) (or (:erro body) (:erros body))) {:ok nil}
      :else                                                 {:error {:code :unavailable}})))
