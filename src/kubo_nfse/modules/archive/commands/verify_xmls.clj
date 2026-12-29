(ns kubo-nfse.modules.archive.commands.verify-xmls
  (:require
   [clojure.tools.logging :as log]
   [kubo-nfse.integrations.archive.open :refer [open]]
   [kubo-nfse.platform.db.query :as query])
  (:import
   (java.security GeneralSecurityException)))

(defn- check
  "Código do problema, ou nil se o XML foi lido e aberto."
  [ds archive id]
  (try
    (get-in (open ds archive id) [:error :code])
    (catch GeneralSecurityException _ :not-decrypted)))

(defn- mark-verified! [ds id]
  (query/run! ds {:update :archived-xmls :set {:verified-at [:now]} :where [:= :id id]}))

(defn execute
  "Lê do R2 e abre os `limit` XMLs há mais tempo sem conferência. Os com problema voltam em toda
  execução, e o log repete o erro até alguém resolver."
  [{:keys [ds archive]} {:keys [limit]}]
  (loop [[id & others] (map :id (query/run! ds {:select   [:id]
                                                :from     :archived-xmls
                                                :where    [:= :content nil]
                                                :order-by [:verified-at]
                                                :limit    limit}))
         damaged       []]
    (let [problem (when id (check ds archive id))]
      (cond
        (or (nil? id) (= :archive-unavailable problem))
        {:ok {:damaged damaged}}

        problem
        (do (log/error "XML com problema no R2:" (str id) (name problem))
            (recur others (conj damaged id)))

        :else
        (do (mark-verified! ds id)
            (recur others damaged))))))
