(ns metabase.era-guardian.api
  "Маршруты `/auth/sso/era-guardian`: вход через ERA Guardian (Authorization Code + PKCE), выход
  (RP-initiated logout) и приём back-channel logout от Keycloak.

    GET  /auth/sso/era-guardian?redirect=/path   начало входа, редирект в Guardian
    GET  /auth/sso/era-guardian/callback         возврат из Guardian с кодом
    GET  /auth/sso/era-guardian/logout           выход из Analyst и из Guardian
    POST /auth/sso/era-guardian/back-channel-logout  уведомление Guardian о завершении сессии"
  (:require
   [clojure.string :as str]
   [java-time.api :as t]
   [metabase.api.macros :as api.macros]
   [metabase.auth-identity.core :as auth-identity]
   [metabase.config.core :as config]
   [metabase.era-guardian.config :as era.config]
   [metabase.era-guardian.crypto :as crypto]
   [metabase.era-guardian.idp :as idp]
   [metabase.era-guardian.provider :as era.provider]
   [metabase.era-guardian.settings]
   [metabase.era-guardian.tokens :as tokens]
   [metabase.request.core :as request]
   [metabase.session.core :as session]
   [metabase.system.core :as system]
   [metabase.util.log :as log]
   [ring.util.codec :as codec]
   [toucan2.core :as t2]))

(set! *warn-on-reflection* true)

(comment metabase.era-guardian.settings/keep-me)

(def ^:private base-path "/auth/sso/era-guardian")
(def ^:private state-cookie "era.analyst.oidc")
(def ^:private id-token-cookie "era.analyst.idt")
(def ^:private state-ttl-seconds 600)

(defn- now-seconds [] (quot (System/currentTimeMillis) 1000))

(defn- site-url []
  (some-> (system/site-url) (str/replace #"/+$" "")))

(defn- redirect-uri []
  (str (site-url) base-path "/callback"))

(defn- secure? [request]
  (or (= "https" (some-> (get-in request [:headers "x-forwarded-proto"]) str/lower-case))
      (= :https (:scheme request))
      (some-> (site-url) (str/starts-with? "https://"))))

(defn- cookie [request value max-age]
  {:value     value
   :path      base-path
   :http-only true
   :same-site :lax
   :secure    (boolean (secure? request))
   :max-age   max-age})

(defn- clear-cookie [response request name]
  (assoc-in response [:cookies name] (cookie request "" 0)))

(defn safe-redirect
  "Путь для возврата после входа: только локальный путь этого приложения, иначе «/»."
  [s]
  (let [s    (some-> s str str/trim)
        site (site-url)
        s    (if (and s site (str/starts-with? s (str site "/")))
               (subs s (count site))
               s)]
    (if (and s
             (str/starts-with? s "/")
             (not (str/starts-with? s "//"))
             (not (str/starts-with? s "/\\"))
             (not (re-find #"[\r\n\t]" s))
             (not (str/starts-with? s base-path)))
      s
      "/")))

(defn- redirect [url]
  {:status 302 :headers {"Location" url "Cache-Control" "no-store"} :body ""})

(defn- error-redirect [code]
  (redirect (str "/auth/login?era_error=" (str/replace (name code) "-" "_"))))

(defn- url-with-params [base params]
  (str base (if (str/includes? base "?") "&" "?")
       (codec/form-encode (into {} (remove (comp nil? val)) params))))

;;; ------------------------------------------------ Вход ------------------------------------------------

(defn initiate
  "Начало входа: state, nonce и code_verifier сохраняются в зашифрованной cookie на 10 минут."
  [request]
  (let [cfg (era.config/config)]
    (if-not (era.config/configured? cfg)
      (error-redirect :config)
      (let [state    (crypto/random-token)
            nonce    (crypto/random-token)
            verifier (crypto/random-token 48)
            target   (safe-redirect (get-in request [:params :redirect]))
            sealed   (crypto/seal (crypto/state-key (:state-key cfg)) state-cookie
                                  {:s state :n nonce :v verifier :r target
                                   :e (+ (now-seconds) state-ttl-seconds)})
            auth-url (url-with-params (idp/endpoint cfg "authorization_endpoint" false)
                                      {"response_type"         "code"
                                       "client_id"             (:client-id cfg)
                                       "redirect_uri"          (redirect-uri)
                                       "scope"                 (:scopes cfg)
                                       "state"                 state
                                       "nonce"                 nonce
                                       "code_challenge"        (crypto/pkce-challenge verifier)
                                       "code_challenge_method" "S256"})]
        (-> (redirect auth-url)
            (assoc-in [:cookies state-cookie] (cookie request sealed state-ttl-seconds)))))))

(defn check-state
  "Проверка state из ответа Guardian против расшифрованной cookie. Возвращает данные cookie или nil."
  [cfg sealed state now]
  (when-let [st (and sealed (crypto/unseal (crypto/state-key (:state-key cfg)) state-cookie sealed))]
    (when (and (number? (:e st))
               (< now (:e st))
               (crypto/constant-time= (:s st) state))
      st)))

(defn verify-id-token
  "Подпись и утверждения ID-токена."
  [cfg id-token nonce]
  (-> (idp/verify-signature cfg id-token)
      (tokens/validate-id-token {:issuer    (:issuer cfg)
                                 :client-id (:client-id cfg)
                                 :nonce     nonce
                                 :now       (now-seconds)
                                 :skew      (:clock-skew-seconds cfg)})))

(defn- login-response [request login-result id-token]
  (let [base (-> (redirect (or (:redirect-url login-result) "/"))
                 (clear-cookie request state-cookie)
                 (assoc-in [:cookies id-token-cookie]
                           (cookie request id-token (* 60 (config/config-int :max-session-age)))))]
    (request/set-session-cookies request base (:session login-result) (t/zoned-date-time (t/zone-id "GMT")))))

(defn callback
  "Возврат из Guardian: проверка state, обмен кода, проверка ID-токена, вход штатным механизмом сессий."
  [request]
  (let [cfg    (era.config/config)
        params (:params request)
        st     (check-state cfg (get-in request [:cookies state-cookie :value]) (:state params) (now-seconds))
        fail   (fn [code]
                 (-> (error-redirect code) (clear-cookie request state-cookie)))]
    (cond
      (not (era.config/configured? cfg))
      (fail :config)

      (nil? st)
      (do (log/warn "ERA Guardian: неверный или просроченный state")
          (fail :invalid-state))

      (:error params)
      (do (log/warnf "ERA Guardian: Guardian вернул ошибку %s" (:error params))
          (fail :idp-error))

      (str/blank? (:code params))
      (fail :invalid-state)

      :else
      (let [verified (try
                       (let [tokens-resp (idp/exchange-code cfg (:code params) (:v st) (redirect-uri))
                             id-token    (get tokens-resp "id_token")]
                         {:id-token id-token
                          :claims   (verify-id-token cfg id-token (:n st))})
                       (catch clojure.lang.ExceptionInfo e
                         (log/warnf "ERA Guardian: ID-токен отклонён: %s" (or (tokens/reason e) (ex-message e)))
                         {:error (case (tokens/reason e)
                                   (:config :idp-unavailable) :config
                                   :invalid-token)}))]
        (if-let [error (:error verified)]
          (fail error)
          (let [result (auth-identity/login! :provider/era-guardian
                                             (assoc request
                                                    :claims       (:claims verified)
                                                    :redirect-url (:r st)
                                                    :device-info  (request/device-info request)))]
            (if (and (true? (:success? result)) (:session result))
              (do (log/infof "ERA Guardian: вход %s" (get-in verified [:claims "email"]))
                  (login-response request result (:id-token verified)))
              (fail (if (#{:no-access :email-missing :config} (:error result))
                      (:error result)
                      :login-failed)))))))))

;;; ------------------------------------------------ Выход ------------------------------------------------

(defn logout
  "Удаляет сессию Analyst и отправляет браузер на end_session_endpoint Guardian с id_token_hint."
  [{:keys [metabase-session-key] :as request}]
  (when-not (str/blank? metabase-session-key)
    (t2/delete! :model/Session :key_hashed (session/hash-session-key metabase-session-key)))
  (let [cfg       (era.config/config)
        id-token  (not-empty (get-in request [:cookies id-token-cookie :value]))
        back-to   (or (:logout-redirect cfg) (str (site-url) "/auth/login?logged_out=1"))
        target    (if (and (era.config/configured? cfg) (:sso-logout? cfg))
                    (try
                      (url-with-params (idp/endpoint cfg "end_session_endpoint" false)
                                       {"client_id"                (:client-id cfg)
                                        "id_token_hint"            id-token
                                        "post_logout_redirect_uri" back-to})
                      (catch Exception e
                        (log/warnf "ERA Guardian: end_session_endpoint недоступен: %s" (ex-message e))
                        back-to))
                    back-to)]
    (-> (redirect target)
        (clear-cookie request id-token-cookie)
        (request/clear-session-cookie))))

(defn back-channel-logout
  "Keycloak сообщает о завершении сессии пользователя: удаляем сессии Analyst, созданные входом через
  Guardian для этого sub. Ответ 200 без тела (Back-Channel Logout 1.0 §2.8)."
  [request]
  (let [cfg   (era.config/config)
        token (or (get-in request [:form-params "logout_token"])
                  (get-in request [:params :logout_token]))]
    (if-not (and (era.config/configured? cfg) (string? token))
      {:status 400 :headers {"Cache-Control" "no-store"} :body "{\"error\":\"invalid_request\"}"}
      (try
        (let [claims (-> (idp/verify-signature cfg token)
                         (tokens/validate-logout-token {:issuer    (:issuer cfg)
                                                        :client-id (:client-id cfg)
                                                        :now       (now-seconds)
                                                        :skew      (:clock-skew-seconds cfg)}))
              sub    (get claims "sub")
              ids    (when sub
                       (t2/select-pks-set :model/AuthIdentity
                                          :provider era.provider/provider-name
                                          :provider_id sub))
              n      (if (seq ids)
                       (t2/delete! :model/Session :auth_identity_id [:in ids])
                       0)]
          (log/infof "ERA Guardian: back-channel logout sub=%s, удалено сессий: %s" sub n)
          {:status 200 :headers {"Cache-Control" "no-store"} :body ""})
        (catch clojure.lang.ExceptionInfo e
          (log/warnf "ERA Guardian: logout-токен отклонён: %s" (or (tokens/reason e) (ex-message e)))
          {:status 400 :headers {"Cache-Control" "no-store"} :body "{\"error\":\"invalid_request\"}"})))))

;;; ------------------------------------------------ Маршруты ------------------------------------------------

#_{:clj-kondo/ignore [:metabase/validate-defendpoint-has-response-schema]}
(api.macros/defendpoint :get "/"
  "Начало входа через ERA Guardian."
  [_route-params _query-params _body request]
  (initiate request))

#_{:clj-kondo/ignore [:metabase/validate-defendpoint-has-response-schema]}
(api.macros/defendpoint :get "/callback"
  "Возврат из ERA Guardian."
  [_route-params _query-params _body request]
  (callback request))

#_{:clj-kondo/ignore [:metabase/validate-defendpoint-has-response-schema]}
(api.macros/defendpoint :get "/logout"
  "Выход из ERA Analyst и ERA Guardian."
  [_route-params _query-params _body request]
  (logout request))

#_{:clj-kondo/ignore [:metabase/validate-defendpoint-has-response-schema]}
(api.macros/defendpoint :post "/back-channel-logout"
  "Back-channel logout от ERA Guardian."
  [_route-params _query-params _body request]
  (back-channel-logout request))

(def ^{:arglists '([request respond raise])} routes
  "`/auth/sso/era-guardian` routes."
  (api.macros/ns-handler *ns*))
