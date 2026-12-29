(ns kubo-nfse.integrations.sefin.fetch-nfse
  (:require
   [kubo-nfse.integrations.sefin.payload :as payload]
   [kubo-nfse.integrations.sefin.request :refer [request!]]))

(defn fetch-nfse
  "Bytes do XML da nota pela chave de acesso: {:ok xml} ou {:error {:code :unavailable}}."
  [endpoints {:keys [environment certificate access-key]}]
  (let [{:keys [status body]} (request! endpoints {:environment environment
                                                   :certificate certificate
                                                   :method      "GET"
                                                   :path        (str "/nfse/" access-key)})
        xml (when (and (= 200 status) (= access-key (:chaveacesso body)))
              (payload/decode (:nfsexmlgzipb64 body)))]
    (if xml
      {:ok xml}
      {:error {:code :unavailable}})))
