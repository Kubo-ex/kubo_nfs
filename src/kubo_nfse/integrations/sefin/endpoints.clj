(ns kubo-nfse.integrations.sefin.endpoints)

(def default
  "Acesso à Sefin Nacional, passado como primeiro argumento às operações."
  {:urls       {"homologation" "https://sefin.producaorestrita.nfse.gov.br/SefinNacional"
                "production"   "https://sefin.nfse.gov.br/SefinNacional"}
   :timeout-ms 60000})
