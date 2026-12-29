(ns kubo-nfse.integrations.sefin.register-event
  (:require
   [kubo-nfse.integrations.sefin.messages :refer [messages]]
   [kubo-nfse.integrations.sefin.payload :as payload]
   [kubo-nfse.integrations.sefin.request :refer [request!]]))

(defn register-event!
  "Envia o pedido assinado de registro de evento. Devolve {:ok xml-do-evento} ou {:error {:code …}}:

  :rejected             a Sefin recusou, com os motivos em :messages; o evento pode já existir
  :certificate-refused  o certificado não foi aceito
  :unknown-result       o evento pode ter sido registrado

  `event`: {:environment :certificate :access-key :event-xml}."
  [endpoints {:keys [environment certificate access-key event-xml]}]
  (let [{:keys [status body]} (request! endpoints {:environment environment
                                                   :certificate certificate
                                                   :method      "POST"
                                                   :path        (str "/nfse/" access-key "/eventos")
                                                   :body        {:pedidoRegistroEventoXmlGZipB64
                                                                 (payload/encode event-xml)}})
        reasons (messages body :erros :erro)
        event   (when (= 201 status) (payload/decode (:eventoxmlgzipb64 body)))]
    (cond
      event                                          {:ok event}
      (and (contains? #{400 422} status) (seq reasons)) {:error {:code :rejected :messages reasons}}
      (contains? #{401 403} status)                  {:error {:code :certificate-refused}}
      :else                                          {:error {:code :unknown-result}})))
