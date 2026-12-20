(ns metabase.era-guardian.idp
  "Обращения к ERA Guardian: discovery, JWKS (с кэшем и перечитыванием при ротации ключей), обмен кода
  на токены."
  (:require
   [clj-http.client :as http]
   [clojure.string :as str]
   [metabase.era-guardian.tokens :as tokens]
   [metabase.util.json :as json]
   [metabase.util.log :as log]))

(set! *warn-on-reflection* true)

(def ^:private cache-ttl-ms (* 10 60 1000))
(def ^:private min-refresh-interval-ms (* 30 1000))

(defonce ^:private cache (atom {}))

(defn reset-cache!
  "Сбрасывает кэш discovery и JWKS (для тестов)."
  []
  (reset! cache {}))

(defn- now-ms [] (System/currentTimeMillis))

(defn- get-json [url timeout-ms]
  (let [resp (http/get url {:accept           :json
                            :as               :string
                            :socket-timeout   timeout-ms
                            :connection-timeout timeout-ms
                            :throw-exceptions false})]
    (when-not (= 200 (:status resp))
      (throw (ex-info (str "ERA Guardian: " url " вернул HTTP " (:status resp))
                      {:era-guardian/reason :idp-unavailable :status (:status resp)})))
    (json/decode (:body resp))))

(defn- cached [k ttl-ms f]
  (let [{:keys [value at]} (get @cache k)]
    (if (and value (< (- (now-ms) at) ttl-ms))
      value
      (let [v (f)]
        (swap! cache assoc k {:value v :at (now-ms)})
        v))))

(defn discovery
  "Документ `.well-known/openid-configuration`. Адреса конечных точек, опубликованные Keycloak, проверяются
  на соответствие issuer: discovery берётся по внутреннему адресу, а issuer — публичный."
  [{:keys [discovery-url http-timeout-ms issuer]}]
  (cached [:discovery discovery-url] cache-ttl-ms
          (fn []
            (let [doc (get-json discovery-url http-timeout-ms)]
              (when-not (= issuer (get doc "issuer"))
                (throw (ex-info (format "ERA Guardian: issuer в discovery (%s) не совпадает с MB_ERA_OIDC_ISSUER (%s)"
                                        (get doc "issuer") issuer)
                                {:era-guardian/reason :config})))
              doc))))

(defn- internal-url
  "Конечные точки для серверных запросов (token, jwks) переводятся на хост discovery-url, если Keycloak
  отдаёт их по публичному адресу: контейнер Analyst ходит в Keycloak по внутренней сети."
  [{:keys [discovery-url issuer]} ^String url]
  (let [base-internal (str/replace discovery-url #"/\.well-known/openid-configuration$" "")]
    (if (and url issuer (str/starts-with? url issuer) (not= base-internal issuer))
      (str base-internal (subs url (count issuer)))
      url)))

(defn endpoint
  "Конечная точка из discovery: `k` — строка вроде \"token_endpoint\". `internal?` — для запросов сервера."
  [cfg k internal?]
  (let [url (get (discovery cfg) k)]
    (when-not url
      (throw (ex-info (str "ERA Guardian: в discovery нет " k) {:era-guardian/reason :config})))
    (if internal? (internal-url cfg url) url)))

(defn- jwks [cfg force?]
  (let [url (endpoint cfg "jwks_uri" true)
        k   [:jwks url]]
    (if force?
      (let [{:keys [at]} (get @cache k)]
        (if (and at (< (- (now-ms) at) min-refresh-interval-ms))
          (:value (get @cache k))
          (let [v (get-json url (:http-timeout-ms cfg))]
            (swap! cache assoc k {:value v :at (now-ms)})
            v)))
      (cached k cache-ttl-ms #(get-json url (:http-timeout-ms cfg))))))

(defn verify-signature
  "Проверка подписи с перечитыванием JWKS, если kid неизвестен."
  [cfg token]
  (try
    (tokens/verify-signature token (jwks cfg false) (:allowed-algs cfg))
    (catch clojure.lang.ExceptionInfo e
      (if (tokens/needs-jwks-refresh? e)
        (do (log/info "ERA Guardian: неизвестный kid, перечитываю JWKS")
            (tokens/verify-signature token (jwks cfg true) (:allowed-algs cfg)))
        (throw e)))))

(defn exchange-code
  "Обмен кода авторизации на токены (client_secret_basic + PKCE code_verifier)."
  [{:keys [client-id client-secret http-timeout-ms] :as cfg} code code-verifier redirect-uri]
  (let [resp (http/post (endpoint cfg "token_endpoint" true)
                        {:basic-auth         [client-id client-secret]
                         :form-params        {:grant_type    "authorization_code"
                                              :code          code
                                              :redirect_uri  redirect-uri
                                              :code_verifier code-verifier}
                         :accept             :json
                         :as                 :string
                         :socket-timeout     http-timeout-ms
                         :connection-timeout http-timeout-ms
                         :throw-exceptions   false})
        body (try (json/decode (:body resp)) (catch Exception _ nil))]
    (when-not (and (= 200 (:status resp)) (map? body) (string? (get body "id_token")))
      (log/warnf "ERA Guardian: обмен кода отклонён: HTTP %s %s" (:status resp) (get body "error"))
      (throw (ex-info "ERA Guardian: обмен кода не удался"
                      {:era-guardian/reason :code-exchange-failed :status (:status resp)})))
    body))
