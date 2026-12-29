(ns kubo-nfse.support.wait)

(defn until
  "Espera `pred` ser verdadeiro, por até 5 segundos. Devolve se conseguiu."
  [pred]
  (let [deadline (+ (System/currentTimeMillis) 5000)]
    (loop []
      (cond
        (pred) true
        (> (System/currentTimeMillis) deadline) false
        :else (do (Thread/sleep 20) (recur))))))
