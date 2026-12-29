(ns kubo-nfse.modules.issuance.domain.state
  "Estados de uma emissão e as transições permitidas (docs/architecture.md).")

(def ^:private transitions
  {:received         #{:signed :failed}
   :signed           #{:sent :failed}
   :sent             #{:authorized :rejected :retrying :failed}
   :retrying         #{:sent :authorized :rejected :failed}
   :authorized       #{:cancel-requested :substituted}
   :cancel-requested #{:canceled :authorized}})

(defn transition
  "Devolve `to` se a mudança for permitida. Uma transição proibida é defeito nosso: lança exceção."
  [from to]
  (if (contains? (transitions from) to)
    to
    (throw (ex-info "Transição de estado proibida" {:from from :to to}))))
