(ns kubo-nfse.modules.events.db.new-secret
  (:require
   [kubo-nfse.modules.events.domain.secret-context :as secret-context]
   [kubo-nfse.platform.crypto.aes-gcm :as aes-gcm]
   [kubo-nfse.platform.crypto.sealed-box :as sealed-box]
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.nio.charset StandardCharsets)
   (java.util Base64)))

(defn generate
  "{:secret Secret, para mostrar uma vez, :secret-enc bytes, para guardar}. Só o worker abre."
  [upload-public-key api-client-id]
  (let [value (str "whsec_" (.encodeToString (.withoutPadding (Base64/getUrlEncoder)) (aes-gcm/random-bytes 32)))]
    {:secret     (secret/secret value)
     :secret-enc (sealed-box/seal upload-public-key (secret-context/build api-client-id)
                                  (.getBytes value StandardCharsets/UTF_8))}))
