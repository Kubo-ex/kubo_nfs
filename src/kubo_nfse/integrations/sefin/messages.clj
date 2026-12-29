(ns kubo-nfse.integrations.sefin.messages)

(defn messages
  "Mensagens da resposta (`alertas`, `erros` ou `erro`) como [{:code :description :details}]. Podem
  conter dados do contribuinte: não registrar em log."
  [body & fields]
  (vec (for [field   fields
             :let    [value (get body field)]
             message (if (map? value) [value] value)
             :when   (map? message)]
         {:code        (:codigo message)
          :description (or (:descricao message) (:mensagem message))
          :details     (:complemento message)})))
