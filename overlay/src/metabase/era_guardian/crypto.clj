(ns metabase.era-guardian.crypto
  "Случайные значения, PKCE и зашифрованная cookie с состоянием входа (AES-256-GCM)."
  (:require
   [clojure.string :as str]
   [metabase.util.json :as json])
  (:import
   (java.nio.charset StandardCharsets)
   (java.security MessageDigest SecureRandom)
   (java.util Base64)
   (javax.crypto Cipher)
   (javax.crypto.spec GCMParameterSpec SecretKeySpec)))

(set! *warn-on-reflection* true)

(def ^:private ^SecureRandom rng (SecureRandom.))

(defn b64url-encode ^String [^bytes bs]
  (.encodeToString (.withoutPadding (Base64/getUrlEncoder)) bs))

(defn b64url-decode ^bytes [^String s]
  (.decode (Base64/getUrlDecoder) s))

(defn random-bytes ^bytes [n]
  (let [bs (byte-array n)]
    (.nextBytes rng bs)
    bs))

(defn random-token
  "Случайная строка base64url из `n` байт (по умолчанию 32, то есть 256 бит)."
  ([] (random-token 32))
  ([n] (b64url-encode (random-bytes n))))

(defn- sha256 ^bytes [^bytes bs]
  (.digest (MessageDigest/getInstance "SHA-256") bs))

(defn- utf8 ^bytes [^String s]
  (.getBytes s StandardCharsets/UTF_8))

(defn pkce-challenge
  "code_challenge для метода S256 (RFC 7636 §4.2)."
  [^String verifier]
  (b64url-encode (sha256 (.getBytes verifier StandardCharsets/US_ASCII))))

(defn constant-time=
  "Сравнение строк за постоянное время. nil не равен ничему."
  [^String a ^String b]
  (boolean (and a b (MessageDigest/isEqual (utf8 a) (utf8 b)))))

;;; ------------------------------------------ Ключ cookie состояния ------------------------------------------

(defonce ^:private process-key (delay (random-bytes 32)))

(defn state-key
  "Ключ AES-256 для cookie состояния: SHA-256 от MB_ERA_OIDC_STATE_KEY или случайный ключ процесса.
  Случайный ключ означает, что вход, начатый до перезапуска Analyst, придётся повторить."
  ^bytes [configured]
  (if (str/blank? configured)
    @process-key
    (sha256 (utf8 configured))))

(def ^:private gcm-iv-bytes 12)
(def ^:private gcm-tag-bits 128)

(defn seal
  "Шифрует `data` (map, сериализуется в JSON) ключом `k`. `aad` связывает шифротекст с назначением
  (например, именем cookie), чтобы его нельзя было подставить в другое место."
  ^String [^bytes k ^String aad data]
  (let [iv     (random-bytes gcm-iv-bytes)
        cipher (doto (Cipher/getInstance "AES/GCM/NoPadding")
                 (.init Cipher/ENCRYPT_MODE (SecretKeySpec. k "AES") (GCMParameterSpec. gcm-tag-bits iv))
                 (.updateAAD (utf8 aad)))
        ct     (.doFinal cipher (utf8 (json/encode data)))
        out    (byte-array (+ (alength iv) (alength ct)))]
    (System/arraycopy iv 0 out 0 (alength iv))
    (System/arraycopy ct 0 out (alength iv) (alength ct))
    (b64url-encode out)))

(defn unseal
  "Расшифровывает и проверяет значение из [[seal]]. Возвращает map с ключами-keyword или nil, если
  значение подделано, повреждено или зашифровано другим ключом."
  [^bytes k ^String aad ^String sealed]
  (try
    (let [bs (b64url-decode sealed)]
      (when (> (alength bs) (+ gcm-iv-bytes 16))
        (let [cipher (doto (Cipher/getInstance "AES/GCM/NoPadding")
                       (.init Cipher/DECRYPT_MODE (SecretKeySpec. k "AES")
                              (GCMParameterSpec. gcm-tag-bits bs 0 gcm-iv-bytes))
                       (.updateAAD (utf8 aad)))
              pt     (.doFinal cipher bs gcm-iv-bytes (- (alength bs) gcm-iv-bytes))]
          (json/decode+kw (String. pt StandardCharsets/UTF_8)))))
    (catch Exception _
      nil)))
