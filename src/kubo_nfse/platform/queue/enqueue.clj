(ns kubo-nfse.platform.queue.enqueue
  (:require
   [kubo-nfse.platform.db.jsonb :as jsonb]
   [kubo-nfse.platform.db.query :as query]))

(defn enqueue!
  "Cria um job e devolve o id. Use a conexão da transação do comando, para que o job só
  exista se a mudança de estado for confirmada.

  Com `:unique-key`, devolve nil se já houver um job pendente ou em execução com a mesma chave."
  [connectable {:keys [queue kind payload unique-key delay-ms max-attempts]
                :or   {queue "default" payload {} delay-ms 0 max-attempts 20}}]
  (-> (query/run! connectable
                  {:insert-into :jobs
                   :values      [{:queue        queue
                                  :kind         kind
                                  :payload      (jsonb/encode payload)
                                  :unique-key   unique-key
                                  :max-attempts max-attempts
                                  :run-at       [:+ [:now] [:* delay-ms [:raw "interval '1 millisecond'"]]]}]
                   :on-conflict [:unique-key
                                 {:where [:and
                                          [:<> :unique-key nil]
                                          [:in :state [[:inline "available"] [:inline "running"]]]]}]
                   :do-nothing  true
                   :returning   [:id]})
      first
      :id))
