(ns kubo-nfse.platform.http.wrap-environment
  (:require
   [kubo-nfse.platform.http.error-response :as error-response]))

(def ^:private environments #{"homologation" "production"})

(defn wrap-environment
  "Exige o cabeçalho `Kubo-Environment` e põe o valor em `:environment`. Use nas rotas que falam com
  a Sefin ou o ADN. Não há padrão: supor um ambiente emitiria a nota no lugar errado (ADR-0012)."
  [handler]
  (fn [request]
    (let [environment (get-in request [:headers "kubo-environment"])]
      (if (environments environment)
        (handler (assoc request :environment environment))
        (error-response/build 400 "invalid_environment"
                              "Envie o cabeçalho Kubo-Environment com homologation ou production.")))))
