(ns kubo-nfse.platform.queue.backoff)

(def ^:private base-ms 5000)
(def ^:private max-ms (* 60 60 1000))

(defn delay-ms
  "Espera antes da próxima tentativa: dobra a cada falha, até 1 hora.
  `jitter` (0 a 1) soma até 20%, para que falhas simultâneas não voltem todas juntas."
  [attempt jitter]
  (let [exponent (min 20 (max 0 (dec attempt)))
        delay    (min max-ms (* base-ms (bit-shift-left 1 exponent)))]
    (long (* delay (+ 1 (* 0.2 jitter))))))
