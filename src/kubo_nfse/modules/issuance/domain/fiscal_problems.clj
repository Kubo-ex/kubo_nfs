(ns kubo-nfse.modules.issuance.domain.fiscal-problems
  "Regras que cruzam campos ou dependem do contribuinte. Só entram aqui as que valem em qualquer
  município; as que dependem do convênio do município ficam com a Sefin
  (docs/specs/regras-da-dps.md)."
  (:require
   [clojure.string :as str]))

(defn- rate-problem [{:keys [simples-nacional special-tax-regime]}
                     {:keys [iss simples-apuration]}]
  (let [{:keys [taxation withheld-by rate]} iss
        in-simples? (and (= "me_epp" simples-nacional) (= "all_in_simples" simples-apuration))]
    (cond
      (and rate (not= "taxable" taxation))
      "só pode ser informada em operação tributável (E0602)"

      (and rate (= "mei" simples-nacional))
      "não pode ser informada por MEI (E0600)"

      (and rate (not= "none" special-tax-regime))
      "não pode ser informada com regime especial de tributação (E0604)"

      (and rate in-simples? (not withheld-by))
      "não pode ser informada quando o ISS é apurado pelo Simples sem retenção (E0625, E0631)"

      (and (not rate) in-simples? withheld-by (= "taxable" taxation) (= "none" special-tax-regime))
      "obrigatória quando há retenção e o ISS é apurado pelo Simples (E0621, E0628)")))

(defn- immunity-problem [{{:keys [taxation immunity]} :iss}]
  (cond
    (and (= "immune" taxation) (not immunity)) "obrigatória quando taxation é immune"
    (and immunity (not= "immune" taxation))    "só pode ser informada quando taxation é immune"))

(defn- withheld-by-problem [{:keys [iss customer]}]
  (when (:withheld-by iss)
    (cond
      (not customer)                    "a retenção exige os dados do tomador"
      (not= "taxable" (:taxation iss)) "só há retenção em operação tributável")))

(defn- simples-apuration-problem [{:keys [simples-nacional]} {:keys [simples-apuration]}]
  (cond
    (and (= "me_epp" simples-nacional) (not simples-apuration))
    "obrigatória para ME/EPP optante do Simples Nacional"

    (and simples-apuration (not= "me_epp" simples-nacional))
    "só pode ser informada por ME/EPP optante do Simples Nacional"))

(defn- discount-problem [{{:keys [service unconditional-discount conditional-discount]} :amounts}]
  (when (> (+ (or unconditional-discount 0M) (or conditional-discount 0M)) service)
    "os descontos passam do valor do serviço"))

(defn- simples-percentage-problem [{:keys [simples-nacional]} {:keys [approximate-taxes]}]
  (when (and (:simples-percentage approximate-taxes) (= "not_opted" simples-nacional))
    "só pode ser informado por optante do Simples Nacional"))

(def ^:private situations-without-taxation
  "CSTs sem o grupo de tributação do IBS/CBS (NT 009, item 2.16)."
  #{"400" "410" "820"})

(defn- operation-code-problem [{{:keys [tax-situation operation-code]} :ibs-cbs}]
  (when (and operation-code (situations-without-taxation tax-situation))
    (str "não pode ser informado com a situação tributária " tax-situation)))

(defn- classification-problem [{{:keys [tax-situation tax-classification]} :ibs-cbs}]
  (when (and tax-situation (not (str/starts-with? tax-classification tax-situation)))
    "deve começar com a situação tributária"))

(defn fiscal-problems
  "Problemas de um pedido que já tem o formato certo, no mesmo formato dos erros de validação:
  {:iss {:rate [\"…\"]}}. Devolve nil se não houver."
  [taxpayer request]
  (reduce (fn [problems [path message]]
            (cond-> problems message (assoc-in path [message])))
          nil
          {[:iss :rate]                             (rate-problem taxpayer request)
           [:iss :immunity]                         (immunity-problem request)
           [:iss :withheld-by]                      (withheld-by-problem request)
           [:simples-apuration]                     (simples-apuration-problem taxpayer request)
           [:amounts :unconditional-discount]       (discount-problem request)
           [:approximate-taxes :simples-percentage] (simples-percentage-problem taxpayer request)
           [:ibs-cbs :operation-code]               (operation-code-problem request)
           [:ibs-cbs :tax-classification]           (classification-problem request)}))
