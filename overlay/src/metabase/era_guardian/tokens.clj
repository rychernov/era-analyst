(ns metabase.era-guardian.tokens
  "Проверка JWT от ERA Guardian: подпись по JWKS со списком разрешённых алгоритмов, затем утверждения
  ID-токена (OpenID Connect Core 1.0 §3.1.3.7) или logout-токена (Back-Channel Logout 1.0 §2.6).

  Ошибки бросаются как ex-info с ключом `:era-guardian/reason` (keyword) — по нему тесты и журнал
  различают причину, а пользователь видит одно общее сообщение."
  (:require
   [buddy.core.keys :as keys]
   [buddy.sign.jws :as jws]
   [clojure.string :as str]
   [metabase.era-guardian.crypto :as crypto]
   [metabase.util.json :as json])
  (:import
   (java.nio.charset StandardCharsets)))

(set! *warn-on-reflection* true)

(defn- fail!
  ([reason] (fail! reason nil))
  ([reason details]
   (throw (ex-info (str "ERA Guardian: токен отклонён: " (name reason))
                   (merge {:era-guardian/reason reason} details)))))

(defn reason
  "Причина отказа из исключения [[verify-signature]] / [[validate-*]], или nil для чужих исключений."
  [e]
  (:era-guardian/reason (ex-data e)))

;;; ------------------------------------------------ Подпись ------------------------------------------------

(def ^:private alg->buddy
  {"RS256" :rs256 "RS384" :rs384 "RS512" :rs512
   "PS256" :ps256 "PS384" :ps384 "PS512" :ps512
   "ES256" :es256 "ES384" :es384 "ES512" :es512})

(def ^:private alg->kty
  {"RS" "RSA" "PS" "RSA" "ES" "EC"})

(defn decode-header
  "Заголовок JWS compact serialization без проверки подписи."
  [^String token]
  (let [parts (str/split (or token "") #"\." -1)]
    (when-not (= 3 (count parts))
      (fail! :malformed))
    (try
      (let [h (json/decode (String. (crypto/b64url-decode (first parts)) StandardCharsets/UTF_8))]
        (when-not (map? h) (fail! :malformed))
        h)
      (catch clojure.lang.ExceptionInfo e (throw e))
      (catch Exception _ (fail! :malformed)))))

(defn- select-jwk
  "Ключ из JWKS для заголовка: по kid, а без kid — единственный подходящий по типу ключ."
  [jwks {:strs [kid alg]}]
  (let [kty        (alg->kty (subs alg 0 2))
        candidates (->> (get jwks "keys")
                        (filter map?)
                        (filter #(= kty (get % "kty")))
                        (filter #(contains? #{nil "sig"} (get % "use")))
                        (filter #(contains? #{nil alg} (get % "alg"))))
        matching   (if kid
                     (filter #(= kid (get % "kid")) candidates)
                     candidates)]
    (when (= 1 (count matching))
      (first matching))))

(defn verify-signature
  "Проверяет подпись `token` ключом из `jwks` (разобранный JSON, ключи-строки) и возвращает
  утверждения (map, ключи-строки). Алгоритм должен входить в `allowed-algs` (строки вида \"RS256\");
  `none` и HMAC не поддерживаются вовсе, поэтому подмена алгоритма невозможна."
  [token jwks allowed-algs]
  (let [header (decode-header token)
        alg    (get header "alg")]
    (when-not (and (string? alg) (alg->buddy alg) (contains? (set allowed-algs) alg))
      (fail! :alg-not-allowed {:alg alg}))
    (when (contains? header "crit")
      (fail! :unsupported-crit))
    (let [jwk (or (select-jwk jwks header)
                  (fail! :unknown-key {:kid (get header "kid")}))
          pk  (try
                (keys/jwk->public-key (update-keys jwk keyword))
                (catch Exception _ (fail! :bad-key {:kid (get jwk "kid")})))
          payload (try
                    (jws/unsign token pk {:alg (alg->buddy alg)})
                    (catch Exception _ (fail! :bad-signature)))]
      (try
        (let [claims (json/decode (String. ^bytes payload StandardCharsets/UTF_8))]
          (when-not (map? claims) (fail! :malformed))
          claims)
        (catch clojure.lang.ExceptionInfo e (throw e))
        (catch Exception _ (fail! :malformed))))))

(defn needs-jwks-refresh?
  "Подпись не проверилась из-за неизвестного kid — стоит перечитать JWKS (ротация ключей realm)."
  [e]
  (= :unknown-key (reason e)))

;;; ------------------------------------------------ Утверждения ------------------------------------------------

(defn- numeric [claims k]
  (let [v (get claims k)]
    (when (some? v)
      (if (number? v) (long v) (fail! :malformed {:claim k})))))

(defn- audiences [claims]
  (let [aud (get claims "aud")]
    (cond
      (string? aud)     #{aud}
      (sequential? aud) (set aud)
      :else             #{})))

(defn- validate-common!
  [claims {:keys [issuer client-id now skew]}]
  (let [now  (long now)
        skew (long skew)]
    (when-not (= issuer (get claims "iss"))
      (fail! :wrong-issuer {:iss (get claims "iss")}))
    (let [aud (audiences claims)]
      (when-not (contains? aud client-id)
        (fail! :wrong-audience {:aud (get claims "aud")}))
      (let [azp (get claims "azp")]
        (when (and (or (> (count aud) 1) (some? azp))
                   (not= client-id azp))
          (fail! :wrong-azp {:azp azp}))))
    (let [iat (numeric claims "iat")
          nbf (numeric claims "nbf")]
      (when-not iat (fail! :missing-iat))
      (when (> iat (+ now skew)) (fail! :issued-in-future))
      (when (and nbf (> nbf (+ now skew))) (fail! :not-yet-valid)))
    claims))

(defn validate-id-token
  "Проверяет утверждения ID-токена. `opts`: :issuer, :client-id, :nonce (ожидаемый), :now (секунды
  эпохи), :skew (секунды). Возвращает claims."
  [claims {:keys [nonce now skew] :as opts}]
  (validate-common! claims opts)
  (let [exp (numeric claims "exp")]
    (when-not exp (fail! :missing-exp))
    (when (<= (+ exp (long skew)) (long now)) (fail! :expired)))
  (when-not (and (string? (get claims "sub")) (not (str/blank? (get claims "sub"))))
    (fail! :missing-sub))
  (when-not (crypto/constant-time= nonce (get claims "nonce"))
    (fail! :wrong-nonce))
  claims)

(def backchannel-logout-event
  "http://schemas.openid.net/event/backchannel-logout")

(defn validate-logout-token
  "Проверяет утверждения logout-токена back-channel logout. Возвращает claims."
  [claims {:keys [now skew max-age] :or {max-age 300} :as opts}]
  (validate-common! claims opts)
  (when-let [exp (numeric claims "exp")]
    (when (<= (+ exp (long skew)) (long now)) (fail! :expired)))
  (when (< (+ (numeric claims "iat") (long max-age) (long skew)) (long now))
    (fail! :expired))
  (let [events (get claims "events")]
    (when-not (and (map? events) (contains? events backchannel-logout-event))
      (fail! :missing-logout-event)))
  (when (contains? claims "nonce")
    (fail! :nonce-in-logout-token))
  (when-not (or (string? (get claims "sub")) (string? (get claims "sid")))
    (fail! :missing-sub))
  claims)
