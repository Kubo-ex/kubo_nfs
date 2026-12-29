(ns kubo-nfse.modules.events.domain.webhook-url
  (:import
   (java.net URI URISyntaxException)))

(defn valid?
  "HTTPS, com servidor e sem usuário nem fragmento. `http-allowed?` só em desenvolvimento ou rede
  interna. O endereço IP é conferido na entrega, porque o DNS pode mudar."
  [http-allowed? url]
  (and (string? url)
       (<= (count url) 2000)
       (try
         (let [uri (URI. url)]
           (boolean (and (contains? (if http-allowed? #{"https" "http"} #{"https"}) (.getScheme uri))
                         (.getHost uri)
                         (<= -1 (.getPort uri) 65535)
                         (nil? (.getRawUserInfo uri))
                         (nil? (.getRawFragment uri)))))
         (catch URISyntaxException _ false))))
