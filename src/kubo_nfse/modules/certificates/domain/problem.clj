(ns kubo-nfse.modules.certificates.domain.problem
  (:require
   [kubo-nfse.modules.certificates.domain.holder :as holder])
  (:import
   (java.security.cert X509Certificate)
   (java.time Instant)))

(defn- same-holder?
  "Filiais usam o certificado da matriz: para CNPJ, basta a mesma raiz (8 primeiras posições)."
  [taxpayer-document certificate-document]
  (or (= taxpayer-document certificate-document)
      (and (= 14 (count taxpayer-document) (count certificate-document))
           (= (subs taxpayer-document 0 8) (subs certificate-document 0 8)))))

(defn problem
  "Motivo para recusar o certificado, ou nil se ele serve para o contribuinte."
  [taxpayer-document ^X509Certificate certificate ^Instant now]
  (cond
    (.isAfter now (.toInstant (.getNotAfter certificate)))
    :expired

    (.isBefore now (.toInstant (.getNotBefore certificate)))
    :not-yet-valid

    (not (same-holder? taxpayer-document (holder/document certificate)))
    :different-holder))
