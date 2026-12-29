(ns kubo-nfse.integrations.sefin.find-access-key
  (:require
   [kubo-nfse.integrations.sefin.request :refer [request!]]))

(defn find-access-key
  "Chave de acesso da nota gerada a partir da DPS. Devolve {:ok chave}, {:ok nil} se a Sefin afirma
  que não há nota, ou {:error {:code :unavailable}} se não deu para saber.

  Um 404 sem o JSON da Sefin (rota errada, proxy) não prova que a nota não existe."
  [endpoints {:keys [environment certificate dps-id]}]
  (let [{:keys [status body]} (request! endpoints {:environment environment
                                                   :certificate certificate
                                                   :method      "GET"
                                                   :path        (str "/dps/" dps-id)})]
    (cond
      (and (= 200 status) (= dps-id (:iddps body)) (:chaveacesso body)) {:ok (:chaveacesso body)}
      (and (= 404 status) (:erro body))                                 {:ok nil}
      :else                                                             {:error {:code :unavailable}})))
