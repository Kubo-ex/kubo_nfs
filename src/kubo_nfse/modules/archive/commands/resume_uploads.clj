(ns kubo-nfse.modules.archive.commands.resume-uploads
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.integrations.archive.schedule :refer [schedule!]]
   [kubo-nfse.platform.db.query :as query]))

(defn execute
  "Reagenda os XMLs que ainda estão no banco e cujo job acabou sem sucesso."
  [{:keys [ds]} _]
  (let [stuck   (query/run! ds {:select [:x.id]
                                :from   [[:archived-xmls :x]]
                                :where  [:and
                                         [:<> :x.content nil]
                                         [:not [:exists {:select [1]
                                                         :from   [[:jobs :j]]
                                                         :where  [:and
                                                                  [:= :j.unique-key [:|| "archive_xml:" [:cast :x.id :text]]]
                                                                  [:in :j.state [[:inline "available"] [:inline "running"]]]]}]]]})
        resumed (filterv #(schedule! ds % 0) (map :id stuck))]
    (when (seq resumed)
      (log/warn "Envios ao R2 retomados:" (count resumed)))
    {:ok {:resumed resumed}}))
