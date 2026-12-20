(ns metabase.era-guardian.tokens-test
  "Проверка подписи и утверждений ID-токена и logout-токена ERA Guardian."
  (:require
   [buddy.core.keys :as keys]
   [buddy.sign.jwt :as jwt]
   [clojure.string :as str]
   [clojure.test :refer :all]
   [metabase.era-guardian.crypto :as crypto]
   [metabase.era-guardian.tokens :as tokens]
   [metabase.util.json :as json])
  (:import
   (java.nio.charset StandardCharsets)
   (java.security KeyPairGenerator)))

(set! *warn-on-reflection* true)

(defn- rsa-pair []
  (.generateKeyPair (doto (KeyPairGenerator/getInstance "RSA") (.initialize 2048))))

(def ^:private kp (rsa-pair))
(def ^:private other-kp (rsa-pair))

(defn- jwk [^java.security.KeyPair pair kid]
  (-> (keys/public-key->jwk (.getPublic pair))
      (update-keys name)
      (assoc "kid" kid "use" "sig" "alg" "RS256")))

(def ^:private jwks {"keys" [(jwk kp "k1")]})

(def ^:private issuer "https://guardian.era.test/realms/rpa")
(def ^:private client-id "era-analyst")
(def ^:private now 1800000000)

(defn- claims [& {:as overrides}]
  (merge {:iss issuer :aud client-id :azp client-id :sub "user-1"
          :iat now :exp (+ now 300) :nonce "n-1" :email "iivanov@era.test"}
         overrides))

(defn- sign
  ([c] (sign c kp "k1"))
  ([c ^java.security.KeyPair pair kid]
   (jwt/sign c (.getPrivate pair) {:alg :rs256 :header {:kid kid}})))

(def ^:private opts {:issuer issuer :client-id client-id :nonce "n-1" :now now :skew 60})

(defn- reason-of [f]
  (try (f) nil (catch clojure.lang.ExceptionInfo e (tokens/reason e))))

(defn- verify [token]
  (-> (tokens/verify-signature token jwks #{"RS256"})
      (tokens/validate-id-token opts)))

(defn- b64 [s] (crypto/b64url-encode (.getBytes ^String s StandardCharsets/UTF_8)))

(deftest valid-id-token-test
  (testing "корректный токен принимается"
    (is (= "user-1" (get (verify (sign (claims))) "sub")))))

(deftest signature-test
  (testing "подпись чужим ключом"
    (is (= :unknown-key (reason-of #(verify (sign (claims) other-kp "k2"))))))
  (testing "чужой ключ с известным kid"
    (is (= :bad-signature (reason-of #(verify (sign (claims) other-kp "k1"))))))
  (testing "изменённое тело токена"
    (let [[h _ s] (str/split (sign (claims)) #"\.")
          forged  (str h "." (b64 (json/encode (claims :sub "admin"))) "." s)]
      (is (= :bad-signature (reason-of #(verify forged))))))
  (testing "alg none"
    (let [token (str (b64 (json/encode {:alg "none" :kid "k1"})) "." (b64 (json/encode (claims))) ".")]
      (is (= :alg-not-allowed (reason-of #(verify token))))))
  (testing "HS256 с открытым ключом в роли секрета (подмена алгоритма)"
    (let [token (jwt/sign (claims) "secret" {:alg :hs256 :header {:kid "k1"}})]
      (is (= :alg-not-allowed (reason-of #(verify token))))))
  (testing "алгоритм вне списка разрешённых"
    (let [token (jwt/sign (claims) (.getPrivate ^java.security.KeyPair kp) {:alg :rs512 :header {:kid "k1"}})]
      (is (= :alg-not-allowed (reason-of #(verify token))))))
  (testing "мусор вместо токена"
    (is (= :malformed (reason-of #(verify "abc"))))
    (is (= :malformed (reason-of #(verify "a.b.c"))))))

(deftest claims-test
  (testing "просроченный токен"
    (is (= :expired (reason-of #(verify (sign (claims :exp (- now 61))))))))
  (testing "просрочен, но в пределах допуска часов"
    (is (some? (verify (sign (claims :exp (- now 30)))))))
  (testing "без exp"
    (is (= :missing-exp (reason-of #(verify (sign (dissoc (claims) :exp)))))))
  (testing "выпущен в будущем"
    (is (= :issued-in-future (reason-of #(verify (sign (claims :iat (+ now 120))))))))
  (testing "nbf в будущем"
    (is (= :not-yet-valid (reason-of #(verify (sign (claims :nbf (+ now 120))))))))
  (testing "чужой issuer"
    (is (= :wrong-issuer (reason-of #(verify (sign (claims :iss "https://evil.test/realms/rpa")))))))
  (testing "чужая аудитория"
    (is (= :wrong-audience (reason-of #(verify (sign (claims :aud "era-conductor" :azp "era-conductor")))))))
  (testing "несколько аудиторий без azp нашего клиента"
    (is (= :wrong-azp (reason-of #(verify (sign (claims :aud [client-id "account"] :azp "account")))))))
  (testing "несколько аудиторий с azp нашего клиента"
    (is (some? (verify (sign (claims :aud [client-id "account"]))))))
  (testing "неверный nonce"
    (is (= :wrong-nonce (reason-of #(verify (sign (claims :nonce "other")))))))
  (testing "нет nonce"
    (is (= :wrong-nonce (reason-of #(verify (sign (dissoc (claims) :nonce)))))))
  (testing "ожидаемый nonce не задан"
    (is (= :wrong-nonce (reason-of #(tokens/validate-id-token
                                     (tokens/verify-signature (sign (claims)) jwks #{"RS256"})
                                     (assoc opts :nonce nil))))))
  (testing "нет sub"
    (is (= :missing-sub (reason-of #(verify (sign (dissoc (claims) :sub))))))))

(deftest jwks-selection-test
  (testing "ключ шифрования (use=enc) не используется для проверки подписи"
    (let [jwks' {"keys" [(assoc (jwk kp "k1") "use" "enc")]}]
      (is (= :unknown-key (reason-of #(tokens/verify-signature (sign (claims)) jwks' #{"RS256"}))))))
  (testing "без kid подходит единственный ключ"
    (let [token (jwt/sign (claims) (.getPrivate ^java.security.KeyPair kp) {:alg :rs256})]
      (is (some? (tokens/verify-signature token jwks #{"RS256"}))))))

(defn- logout-claims [& {:as overrides}]
  (merge {:iss issuer :aud client-id :sub "user-1" :sid "s-1" :iat now :exp (+ now 120) :jti "j-1"
          :typ "Logout" :events {tokens/backchannel-logout-event {}}}
         overrides))

(defn- verify-logout [token]
  (-> (tokens/verify-signature token jwks #{"RS256"})
      (tokens/validate-logout-token (dissoc opts :nonce))))

(deftest logout-token-test
  (testing "корректный logout-токен"
    (is (= "user-1" (get (verify-logout (sign (logout-claims))) "sub"))))
  (testing "без события backchannel-logout"
    (is (= :missing-logout-event (reason-of #(verify-logout (sign (logout-claims :events {})))))))
  (testing "ID-токен вместо logout-токена (есть nonce)"
    (is (= :nonce-in-logout-token (reason-of #(verify-logout (sign (logout-claims :nonce "n")))))))
  (testing "старый logout-токен"
    (is (= :expired (reason-of #(verify-logout (sign (logout-claims :iat (- now 1000) :exp nil)))))))
  (testing "чужая аудитория"
    (is (= :wrong-audience (reason-of #(verify-logout (sign (logout-claims :aud "other")))))))
  (testing "подпись чужим ключом"
    (is (= :bad-signature (reason-of #(verify-logout (sign (logout-claims) other-kp "k1")))))))
