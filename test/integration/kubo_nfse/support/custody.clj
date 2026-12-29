(ns kubo-nfse.support.custody
  "Chaves de custódia só dos testes."
  (:require
   [kubo-nfse.platform.crypto.custody-keys :as custody-keys]))

(def ^:private generated (delay (custody-keys/generate "k1")))

(defn api-config []
  {:upload-public-key (:upload-public-key @generated) :upload-private-key nil :keks nil})

(defn worker-config []
  {:upload-public-key nil :upload-private-key (:upload-private-key @generated) :keks (:keks @generated)})

(defn deps
  "Dependências dos comandos, da api e do worker juntas."
  [ds]
  {:ds                 ds
   :environment        "homologation"
   :upload-public-key  (custody-keys/public-key (:upload-public-key @generated))
   :upload-private-key (custody-keys/private-key (:upload-private-key @generated))
   :keyring            (custody-keys/keyring (:keks @generated))})
