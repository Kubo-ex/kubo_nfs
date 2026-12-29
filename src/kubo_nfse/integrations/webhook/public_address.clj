(ns kubo-nfse.integrations.webhook.public-address
  (:import
   (java.net Inet4Address InetAddress)))

(def ^:private reserved-ipv4
  "Faixas que não são da internet pública e que `InetAddress` não reconhece: [prefixo bits]."
  [[[0 0 0 0] 8] [[100 64 0 0] 10] [[192 0 0 0] 24] [[192 0 2 0] 24] [[192 88 99 0] 24]
   [[198 18 0 0] 15] [[198 51 100 0] 24] [[203 0 113 0] 24] [[240 0 0 0] 4]])

(defn- ipv4-number [octets]
  (reduce #(+ (* 256 %1) (bit-and %2 0xFF)) 0 octets))

(defn- in-range? [address [prefix bits]]
  (let [shift (- 32 bits)]
    (= (bit-shift-right (ipv4-number address) shift) (bit-shift-right (ipv4-number prefix) shift))))

(defn- public-ipv6?
  "Só 2000::/3, sem 2001::/23 (protocolos, Teredo), 2001:db8::/32 (exemplos) e 2002::/16 (6to4, que
  embute um IPv4)."
  [bytes]
  (let [[a b c d] (map #(bit-and % 0xFF) bytes)]
    (and (= 0x20 (bit-and a 0xE0))
         (not (and (= [0x20 0x01] [a b]) (< c 0x02)))
         (not= [0x20 0x01 0x0D 0xB8] [a b c d])
         (not= [0x20 0x02] [a b]))))

(defn public?
  "Falso para qualquer endereço da própria máquina, da rede interna ou reservado."
  [^InetAddress address]
  (let [bytes (vec (.getAddress address))]
    (not (or (.isAnyLocalAddress address)
             (.isLoopbackAddress address)
             (.isLinkLocalAddress address)
             (.isSiteLocalAddress address)
             (.isMulticastAddress address)
             (if (instance? Inet4Address address)
               (some #(in-range? bytes %) reserved-ipv4)
               (not (public-ipv6? bytes)))))))
