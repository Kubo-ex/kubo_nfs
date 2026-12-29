(ns kubo-nfse.platform.http.client-tls
  (:require
   [kubo-nfse.platform.secret :as secret])
  (:import
   (java.security.cert X509Certificate)
   (javax.net.ssl KeyManager SSLContext TrustManager X509ExtendedKeyManager)))

(defn- key-manager
  "Apresenta sempre o certificado dado. O gerenciador do JDK, quando a lista de autoridades do
  servidor não inclui a emissora, segue sem certificado e sem avisar."
  [{:keys [private-key chain]}]
  (let [certificates (into-array X509Certificate chain)]
    (proxy [X509ExtendedKeyManager] []
      (chooseClientAlias [_ _ _] "titular")
      (chooseEngineClientAlias [_ _ _] "titular")
      (getClientAliases [_ _] (into-array String ["titular"]))
      (getCertificateChain [_] certificates)
      (getPrivateKey [_] (secret/reveal private-key)))))

(defn ssl-context
  "TLS com certificado de cliente (mTLS). `trust-managers` nil usa as autoridades do JDK."
  ^SSLContext [certificate trust-managers]
  (doto (SSLContext/getInstance "TLS")
    (.init (into-array KeyManager [(key-manager certificate)])
           (some->> trust-managers (into-array TrustManager))
           nil)))
