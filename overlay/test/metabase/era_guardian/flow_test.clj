(ns metabase.era-guardian.flow-test
  "state/nonce/PKCE, разбор маппинга групп, решение о доступе, ограничение парольного входа и
  синхронизация групп Metabase."
  (:require
   [clojure.test :refer :all]
   [metabase.era-guardian.api :as era.api]
   [metabase.era-guardian.config :as era.config]
   [metabase.era-guardian.crypto :as crypto]
   [metabase.era-guardian.groups :as era.groups]
   [metabase.era-guardian.password :as era.password]
   [metabase.era-guardian.provider :as era.provider]
   [metabase.permissions.core :as perms]
   [metabase.test :as mt]
   [toucan2.core :as t2]))

(set! *warn-on-reflection* true)

(def ^:private mappings-json
  "{\"RBPA_ANALYST_ADMIN\": \"Administrators\",
    \"RBPA_PLATFORM_ADMIN\": \"Administrators\",
    \"RBPA_ANALYST_VIEWERS\": \"ERA Analyst: просмотр\"}")

(def ^:private base-env
  {"MB_ERA_OIDC_ENABLED"        "true"
   "MB_ERA_OIDC_ISSUER"         "https://guardian.era.test/realms/rpa/"
   "MB_ERA_OIDC_DISCOVERY_URL"  "http://keycloak:8180/realms/rpa/.well-known/openid-configuration"
   "MB_ERA_OIDC_CLIENT_ID"      "era-analyst"
   "MB_ERA_OIDC_CLIENT_SECRET"  "s3cr3t"
   "MB_ERA_OIDC_GROUP_MAPPINGS" mappings-json
   "MB_ERA_LOCAL_ADMIN_EMAIL"   "Admin@Analyst.Local"})

(defmacro ^:private with-env [env & body]
  `(binding [era.config/*env* ~env] ~@body))

;;; ------------------------------------------------ PKCE, state ------------------------------------------------

(deftest pkce-test
  (testing "пример из RFC 7636, приложение B"
    (is (= "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
           (crypto/pkce-challenge "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))))
  (testing "случайные значения уникальны и достаточно длинные"
    (is (= 43 (count (crypto/random-token))))
    (is (not= (crypto/random-token) (crypto/random-token)))))

(deftest sealed-cookie-test
  (let [k (crypto/state-key "test-key")]
    (testing "значение расшифровывается тем же ключом и назначением"
      (is (= {:s "st" :n "no"} (crypto/unseal k "c" (crypto/seal k "c" {:s "st" :n "no"})))))
    (testing "другой ключ, другое назначение или изменённое значение — nil"
      (let [sealed (crypto/seal k "c" {:s "st"})]
        (is (nil? (crypto/unseal (crypto/state-key "other") "c" sealed)))
        (is (nil? (crypto/unseal k "other-cookie" sealed)))
        (is (nil? (crypto/unseal k "c" (str (subs sealed 0 20) "A" (subs sealed 21)))))
        (is (nil? (crypto/unseal k "c" "garbage")))
        (is (nil? (crypto/unseal k "c" "")))))))

(deftest check-state-test
  (with-env base-env
    (let [cfg    (era.config/config)
          k      (crypto/state-key (:state-key cfg))
          sealed (crypto/seal k "era.analyst.oidc" {:s "state-1" :n "nonce-1" :v "ver" :r "/" :e 2000})]
      (testing "совпадающий state до истечения срока"
        (is (= "nonce-1" (:n (era.api/check-state cfg sealed "state-1" 1000)))))
      (testing "неверный state"
        (is (nil? (era.api/check-state cfg sealed "state-2" 1000)))
        (is (nil? (era.api/check-state cfg sealed nil 1000))))
      (testing "просроченная cookie"
        (is (nil? (era.api/check-state cfg sealed "state-1" 2000))))
      (testing "нет cookie или подделка"
        (is (nil? (era.api/check-state cfg nil "state-1" 1000)))
        (is (nil? (era.api/check-state cfg (crypto/seal (crypto/state-key "x") "era.analyst.oidc"
                                                        {:s "state-1" :e 2000})
                                       "state-1" 1000)))))))

(deftest safe-redirect-test
  (mt/with-temporary-setting-values [site-url "https://analyst.era.test"]
    (is (= "/dashboard/1" (era.api/safe-redirect "/dashboard/1")))
    (is (= "/question/2?x=1" (era.api/safe-redirect "https://analyst.era.test/question/2?x=1")))
    (is (= "/" (era.api/safe-redirect "https://evil.test/")))
    (is (= "/" (era.api/safe-redirect "//evil.test/")))
    (is (= "/" (era.api/safe-redirect "/\\evil.test")))
    (is (= "/" (era.api/safe-redirect "/auth/sso/era-guardian/callback")))
    (is (= "/" (era.api/safe-redirect nil)))))

;;; ------------------------------------------------ Настройки и группы ------------------------------------------------

(deftest config-test
  (with-env base-env
    (let [cfg (era.config/config)]
      (is (= "https://guardian.era.test/realms/rpa" (:issuer cfg)) "завершающий / убран")
      (is (true? (era.config/configured? cfg)))
      (is (false? (:password-login? cfg)) "парольный вход по умолчанию выключен")
      (is (true? (:auto-redirect? cfg)))
      (is (= #{"RS256" "PS256" "ES256"} (:allowed-algs cfg)))))
  (testing "без маппинга групп вход не настроен"
    (with-env (dissoc base-env "MB_ERA_OIDC_GROUP_MAPPINGS")
      (is (false? (era.config/configured?)))))
  (testing "некорректный JSON маппинга не ломает приложение, вход не настроен"
    (with-env (assoc base-env "MB_ERA_OIDC_GROUP_MAPPINGS" "{oops")
      (is (nil? (era.config/group-mappings)))
      (is (false? (era.config/configured?)))))
  (testing "секрет из файла"
    (let [f (java.io.File/createTempFile "era" ".secret")]
      (spit f "from-file\n")
      (with-env (assoc base-env "MB_ERA_OIDC_CLIENT_SECRET_FILE" (str f))
        (is (= "from-file" (:client-secret (era.config/config)))))
      (.delete f))))

(deftest parse-group-mappings-test
  (is (= {"rbpa_analyst_admin"   #{"Administrators"}
          "rbpa_platform_admin"  #{"Administrators"}
          "rbpa_analyst_viewers" #{"ERA Analyst: просмотр"}}
         (era.config/parse-group-mappings mappings-json)))
  (is (= {"g" #{"A" "B"}} (era.config/parse-group-mappings "{\"/G\": [\"A\", \"B\"], \"x\": []}")))
  (is (= {} (era.config/parse-group-mappings "")))
  (is (thrown? clojure.lang.ExceptionInfo (era.config/parse-group-mappings "[1]")))
  (is (thrown? clojure.lang.ExceptionInfo (era.config/parse-group-mappings "{\"a\": 1}"))))

(deftest resolve-targets-test
  (let [m (era.config/parse-group-mappings mappings-json)]
    (testing "полный путь Keycloak и другой регистр"
      (is (= #{"rbpa_analyst_admin"} (era.groups/claim-groups {"groups" ["/RBPA_ANALYST_ADMIN"]} "groups")))
      (is (= {:matched #{"rbpa_analyst_admin"} :targets #{"Administrators"} :admin? true}
             (era.groups/resolve-targets m (era.groups/claim-groups {"groups" ["/rbpa_analyst_admin" "/RBPA_CONDUCTOR_ADMIN"]} "groups")))))
    (testing "просмотр"
      (is (= #{"ERA Analyst: просмотр"}
             (:targets (era.groups/resolve-targets m (era.groups/claim-groups {"groups" ["RBPA_ANALYST_VIEWERS"]} "groups"))))))
    (testing "нет групп Analyst"
      (is (empty? (:targets (era.groups/resolve-targets m (era.groups/claim-groups {"groups" ["RBPA_CONDUCTOR_VIEWERS"]} "groups")))))
      (is (empty? (:targets (era.groups/resolve-targets m (era.groups/claim-groups {} "groups"))))))
    (testing "другое имя утверждения и строка вместо списка"
      (is (= #{"a" "b"} (era.groups/claim-groups {"roles" "A, /b"} "roles"))))))

(deftest check-access-test
  (with-env base-env
    (let [cfg (era.config/config)]
      (is (:ok? (era.provider/check-access cfg {"email" "a@b" "groups" ["/RBPA_ANALYST_VIEWERS"]})))
      (is (= :no-access (:error (era.provider/check-access cfg {"email" "a@b" "groups" ["/RBPA_COURIER_ADMIN"]}))))
      (is (= :email-missing (:error (era.provider/check-access cfg {"groups" ["/RBPA_ANALYST_VIEWERS"]})))))
    (is (= {:email "iivanov@era.test" :first_name "Иван" :last_name "Иванов" :sso_source :era-guardian}
           (era.provider/user-data {"email" "IIvanov@ERA.test" "given_name" "Иван" "family_name" "Иванов"})))))

(deftest password-login-test
  (testing "Guardian не настроен — штатное поведение Metabase"
    (with-env {}
      (is (era.password/password-login-allowed? "anyone@x"))))
  (testing "Guardian настроен, флаг выключен — пароль не принимается ни у кого"
    (with-env base-env
      (is (not (era.password/password-login-allowed? "admin@analyst.local")))
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"(?i)password|парол"
                            (era.password/check-password-login! "admin@analyst.local")))))
  (testing "флаг включён — только аварийный администратор"
    (with-env (assoc base-env "MB_ERA_PASSWORD_LOGIN_ENABLED" "true")
      (is (era.password/password-login-allowed? " ADMIN@analyst.local "))
      (is (not (era.password/password-login-allowed? "iivanov@era.test")))))
  (testing "флаг включён, но email администратора не задан — пароль не принимается"
    (with-env (-> base-env (assoc "MB_ERA_PASSWORD_LOGIN_ENABLED" "true") (dissoc "MB_ERA_LOCAL_ADMIN_EMAIL"))
      (is (not (era.password/password-login-allowed? "admin@analyst.local"))))))

(deftest google-login-test
  (testing "Guardian не настроен - вход через Google штатный"
    (with-env {}
      (is (nil? (era.password/check-google-login!)))
      (is (nil? (era.password/check-slack-sso-login!)))))
  (testing "Guardian настроен - вход через Google и Slack закрыт для всех с 403"
    (with-env base-env
      (let [e (try (era.password/check-google-login!) nil
                   (catch clojure.lang.ExceptionInfo e e))]
        (is (= 403 (:status-code (ex-data e))))
        (is (re-find #"(?i)google" (ex-message e))))
      (is (= 403 (try (era.password/check-slack-sso-login!) nil
                      (catch clojure.lang.ExceptionInfo e (:status-code (ex-data e)))))))))

(deftest hide-upsells-setting-test
  (testing "по умолчанию реклама платных функций не скрыта (штатная OSS)"
    (with-env {}
      (is (false? (boolean (:hide-upsells? (era.config/config)))))))
  (testing "MB_ERA_HIDE_UPSELLS=true скрывает рекламу"
    (with-env {"MB_ERA_HIDE_UPSELLS" "true"}
      (is (true? (:hide-upsells? (era.config/config)))))))

;;; ------------------------------------------------ Синхронизация групп (БД) ------------------------------------------------

(deftest sync-user-groups-test
  (with-env base-env
    (mt/with-temp [:model/User {user-id :id} {}
                   :model/PermissionsGroup {other-id :id} {:name "Вручную"}]
      (let [m        (era.config/group-mappings)
            groups   #(t2/select-fn-set :group_id :model/PermissionsGroupMembership :user_id user-id)
            admin-id (:id (perms/admin-group))]
        (try
          (perms/add-user-to-group! user-id other-id)
          (testing "просмотр: группа создаётся и назначается"
            (era.groups/sync-user-groups! user-id m #{"ERA Analyst: просмотр"})
            (let [viewers-id (t2/select-one-pk :model/PermissionsGroup :name "ERA Analyst: просмотр")]
              (is (some? viewers-id))
              (is (contains? (groups) viewers-id))
              (is (not (contains? (groups) admin-id)))
              (testing "повышение до администратора и снятие просмотра"
                (era.groups/sync-user-groups! user-id m #{"Administrators"})
                (is (contains? (groups) admin-id))
                (is (not (contains? (groups) viewers-id)))
                (is (true? (t2/select-one-fn :is_superuser :model/User :id user-id))))
              (testing "группы вне маппинга не трогаются"
                (is (contains? (groups) other-id)))))
          (finally
            (t2/delete! :model/PermissionsGroup :name "ERA Analyst: просмотр")))))))

(deftest password-reset-test
  (mt/with-temp [:model/User {admin-id :id} {:email "admin@analyst.local"}
                 :model/User {user-id :id}  {:email "pp-reset@era.test"}]
    (testing "Guardian не настроен - сброс пароля штатный"
      (with-env {}
        (is (era.password/password-reset-allowed? user-id))))
    (testing "Guardian настроен - ссылка сброса или приглашения не работает для пользователей Guardian"
      (with-env (assoc base-env "MB_ERA_PASSWORD_LOGIN_ENABLED" "true")
        (is (not (era.password/password-reset-allowed? user-id)))
        (is (= 403 (try (era.password/check-password-reset! user-id) nil
                        (catch clojure.lang.ExceptionInfo e (:status-code (ex-data e))))))
        (testing "аварийному администратору сброс разрешён"
          (is (era.password/password-reset-allowed? admin-id)))))
    (testing "аварийный вход выключен - сброс закрыт и для администратора"
      (with-env base-env
        (is (not (era.password/password-reset-allowed? admin-id)))))))
