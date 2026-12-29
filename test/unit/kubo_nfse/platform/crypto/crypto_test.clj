(ns kubo-nfse.platform.crypto.crypto-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [kubo-nfse.platform.crypto.aes-gcm :as aes-gcm]
   [kubo-nfse.platform.crypto.custody-keys :as custody-keys]
   [kubo-nfse.platform.crypto.pkcs12 :as pkcs12]
   [kubo-nfse.platform.crypto.sealed-box :as sealed-box]
   [kubo-nfse.platform.secret :as secret]
   [kubo-nfse.support.pfx :as pfx])
  (:import
   (java.security GeneralSecurityException)))

(defn- text [^bytes bytes] (String. bytes "UTF-8"))
(defn- flip-last [^bytes bytes]
  (let [copy (aclone bytes)
        end  (dec (alength copy))]
    (aset-byte copy end (unchecked-byte (bit-xor 1 (aget copy end))))
    copy))

(deftest aes-gcm
  (let [key       (aes-gcm/random-bytes 32)
        encrypted (aes-gcm/encrypt key "contexto" (.getBytes "segredo"))]
    (is (= "segredo" (text (aes-gcm/decrypt key "contexto" encrypted))))
    (is (not= (seq encrypted) (seq (aes-gcm/encrypt key "contexto" (.getBytes "segredo")))) "nonce novo a cada uso")
    (is (thrown? GeneralSecurityException (aes-gcm/decrypt key "outro" encrypted)))
    (is (thrown? GeneralSecurityException (aes-gcm/decrypt (aes-gcm/random-bytes 32) "contexto" encrypted)))
    (is (thrown? GeneralSecurityException (aes-gcm/decrypt key "contexto" (flip-last encrypted))))))

(deftest sealed-box
  (let [generated   (custody-keys/generate "k1")
        public-key  (custody-keys/public-key (:upload-public-key generated))
        private-key (secret/reveal (custody-keys/private-key (:upload-private-key generated)))
        content     (apply str (repeat 5000 "ç"))
        box         (sealed-box/seal public-key "contexto" (.getBytes ^String content "UTF-8"))]
    (is (= content (text (sealed-box/open private-key "contexto" box))))
    (is (thrown? GeneralSecurityException (sealed-box/open private-key "outro" box)))
    (is (thrown? GeneralSecurityException (sealed-box/open private-key "contexto" (flip-last box))))
    (testing "outra chave privada"
      (let [other (custody-keys/private-key (:upload-private-key (custody-keys/generate "k1")))]
        (is (thrown? GeneralSecurityException (sealed-box/open (secret/reveal other) "contexto" box)))))))

(deftest custody-key-errors-name-the-variable-only
  (let [kek     (secret/reveal (:keks (custody-keys/generate "k1")))
        message #(try (%1 %2) nil (catch Exception e (is (nil? (ex-cause e))) (ex-message e)))]
    (is (= #{"k1" "k0"} (set (keys (:keys (secret/reveal (custody-keys/keyring "CERTIFICATE_KEKS"
                                                                               (secret/secret (str kek "," (str/replace kek "k1:" "k0:"))))))))))
    (is (str/includes? (message custody-keys/public-key nil) "Defina UPLOAD_PUBLIC_KEY"))
    (is (= "UPLOAD_PUBLIC_KEY não tem uma chave válida" (message custody-keys/public-key "abc")))
    (is (= "UPLOAD_PRIVATE_KEY não tem uma chave válida" (message custody-keys/private-key (secret/secret "abc"))))
    (doseq [invalid ["" "sem-id" "k1:YWJj" (str kek "," kek)]]
      (is (= "CERTIFICATE_KEKS não tem uma chave válida" (message #(custody-keys/keyring "CERTIFICATE_KEKS" %) (secret/secret invalid)))
          invalid))))

(deftest read-pfx
  (let [file  (pfx/create {:cnpj "12ABC34501DE35"})
        chars #(.toCharArray ^String %)
        {:keys [private-key chain]} (:ok (pkcs12/read-pfx file (chars pfx/password)))]
    (is (secret/secret? private-key))
    (is (= 1 (count chain)))
    (is (= {:error {:code :wrong-password}} (pkcs12/read-pfx file (chars "errada"))))
    (is (= {:error {:code :unreadable-file}} (pkcs12/read-pfx (.getBytes "lixo") (chars pfx/password))))
    (is (= {:error {:code :unreadable-file}} (pkcs12/read-pfx (byte-array (take 500 file)) (chars pfx/password))))))
