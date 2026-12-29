(ns kubo-nfse.modules.municipalities.domain.state)

(def ^:private by-prefix
  {"11" "RO" "12" "AC" "13" "AM" "14" "RR" "15" "PA" "16" "AP" "17" "TO"
   "21" "MA" "22" "PI" "23" "CE" "24" "RN" "25" "PB" "26" "PE" "27" "AL" "28" "SE" "29" "BA"
   "31" "MG" "32" "ES" "33" "RJ" "35" "SP"
   "41" "PR" "42" "SC" "43" "RS"
   "50" "MS" "51" "MT" "52" "GO" "53" "DF"})

(def all (set (vals by-prefix)))

(defn from-code
  "UF de um código IBGE de município, pelos dois primeiros dígitos; nil se o código não for válido."
  [code]
  (when (and (string? code) (re-matches #"[0-9]{7}" code))
    (by-prefix (subs code 0 2))))
