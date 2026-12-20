(ns metabase.era-guardian.config
  "Настройки входа через ERA Guardian (Keycloak). Читаются только из переменных окружения:
  администратор Metabase не может изменить их через интерфейс.

  Переменная `X_FILE` (путь к файлу, например docker secret) имеет приоритет над `X`."
  (:require
   [clojure.string :as str]
   [metabase.util.json :as json]
   [metabase.util.log :as log]))

(set! *warn-on-reflection* true)

(def ^:dynamic *env*
  "Источник переменных окружения. Переопределяется в тестах."
  nil)

(defn- getenv ^String [^String k]
  (if *env*
    (get *env* k)
    (System/getenv k)))

(defn env
  "Значение переменной `k` или содержимое файла из `k_FILE` (без завершающих пробелов)."
  [k]
  (let [file (getenv (str k "_FILE"))]
    (if (and file (not (str/blank? file)))
      (try
        (str/trim (slurp file))
        (catch Exception e
          (log/errorf "ERA Guardian: не удалось прочитать %s_FILE=%s: %s" k file (ex-message e))
          nil))
      (let [v (getenv k)]
        (when-not (str/blank? v) (str/trim v))))))

(defn- env-bool [k default]
  (if-let [v (env k)]
    (contains? #{"true" "1" "yes" "on"} (str/lower-case v))
    default))

(defn- env-int [k default]
  (if-let [v (env k)]
    (try (Long/parseLong v) (catch NumberFormatException _ default))
    default))

(defn era-version
  "0.13.0: версия ERA Analyst для интерфейса и API - MB_ERA_VERSION (версия стенда, файл VERSION),
  nil - не задана. В образ не зашивается: принятый образ rc выпускается как GA без пересборки,
  меняется только окружение."
  []
  (env "MB_ERA_VERSION"))

(def admin-target
  "Специальное значение в маппинге групп: встроенная группа администраторов Metabase."
  "Administrators")

(defn normalize-group-name
  "Имя группы Guardian для сравнения: без ведущего «/» (полный путь Keycloak), в нижнем регистре."
  [s]
  (some-> s str str/trim (str/replace #"^/+" "") str/lower-case not-empty))

(defn parse-group-mappings
  "JSON-объект «группа Guardian -> группа Metabase или список групп» в map
  {нормализованное-имя-Guardian #{имена групп Metabase}}. При ошибке разбора бросает исключение."
  [s]
  (if (str/blank? s)
    {}
    (let [m (json/decode s)]
      (when-not (map? m)
        (throw (ex-info "MB_ERA_OIDC_GROUP_MAPPINGS: ожидается JSON-объект" {:value s})))
      (reduce-kv (fn [acc k v]
                   (let [targets (cond
                                   (string? v)     [v]
                                   (sequential? v) v
                                   :else (throw (ex-info "MB_ERA_OIDC_GROUP_MAPPINGS: значение должно быть строкой или массивом строк"
                                                         {:key k :value v})))
                         targets (into #{} (comp (map str) (map str/trim) (remove str/blank?)) targets)
                         k'      (normalize-group-name k)]
                     (cond-> acc
                       (and k' (seq targets)) (update k' (fnil into #{}) targets))))
                 {}
                 m))))

(defn config
  "Текущие настройки. Читаются при каждом вызове: значения дешёвые, а тесты подменяют [[*env*]]."
  []
  (let [issuer (some-> (env "MB_ERA_OIDC_ISSUER") (str/replace #"/+$" ""))]
    {:enabled?            (env-bool "MB_ERA_OIDC_ENABLED" false)
     :issuer              issuer
     :discovery-url       (or (env "MB_ERA_OIDC_DISCOVERY_URL")
                              (some-> issuer (str "/.well-known/openid-configuration")))
     :client-id           (env "MB_ERA_OIDC_CLIENT_ID")
     :client-secret       (env "MB_ERA_OIDC_CLIENT_SECRET")
     :scopes              (or (env "MB_ERA_OIDC_SCOPES") "openid profile email")
     :groups-claim        (or (env "MB_ERA_OIDC_GROUPS_CLAIM") "groups")
     :group-mappings-raw  (env "MB_ERA_OIDC_GROUP_MAPPINGS")
     :auto-redirect?      (env-bool "MB_ERA_OIDC_AUTO_REDIRECT" true)
     :password-login?     (env-bool "MB_ERA_PASSWORD_LOGIN_ENABLED" false)
     :local-admin-email   (some-> (env "MB_ERA_LOCAL_ADMIN_EMAIL") str/lower-case)
     :logout-redirect     (env "MB_ERA_OIDC_LOGOUT_REDIRECT")
     ;; false - выход только из Analyst, без RP-initiated logout в Guardian (как ERA_SSO_LOGOUT=false)
     :sso-logout?         (env-bool "MB_ERA_SSO_LOGOUT" true)
     :clock-skew-seconds  (env-int "MB_ERA_OIDC_CLOCK_SKEW_SECONDS" 60)
     :allowed-algs        (into #{}
                                (comp (map str/trim) (remove str/blank?) (map str/upper-case))
                                (str/split (or (env "MB_ERA_OIDC_ALGORITHMS") "RS256,PS256,ES256") #","))
     :state-key           (env "MB_ERA_OIDC_STATE_KEY")
     :source-url          (env "MB_ERA_SOURCE_URL")
     ;; true - скрыть рекламу платных функций Metabase (баннеры, значки, страницы-заглушки)
     :hide-upsells?       (env-bool "MB_ERA_HIDE_UPSELLS" false)
     :http-timeout-ms     (env-int "MB_ERA_OIDC_HTTP_TIMEOUT_MS" 10000)}))

(defn group-mappings
  "Разобранный маппинг групп или nil, если JSON некорректен (ошибка пишется в лог)."
  ([] (group-mappings (config)))
  ([cfg]
   (try
     (parse-group-mappings (:group-mappings-raw cfg))
     (catch Exception e
       (log/errorf "ERA Guardian: некорректный MB_ERA_OIDC_GROUP_MAPPINGS: %s" (ex-message e))
       nil))))

(defn configured?
  "Хватает ли настроек для входа через Guardian."
  ([] (configured? (config)))
  ([{:keys [enabled? issuer discovery-url client-id client-secret] :as cfg}]
   (boolean (and enabled? issuer discovery-url client-id client-secret
                 (seq (group-mappings cfg))))))
