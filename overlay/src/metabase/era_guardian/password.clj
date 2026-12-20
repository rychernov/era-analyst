(ns metabase.era-guardian.password
  "Ограничение парольного входа. Пока вход через ERA Guardian не настроен, Metabase ведёт себя штатно.
  Когда настроен, пароль принимается только при MB_ERA_PASSWORD_LOGIN_ENABLED=true и только для
  локального аварийного администратора MB_ERA_LOCAL_ADMIN_EMAIL."
  (:require
   [clojure.string :as str]
   [metabase.era-guardian.config :as era.config]
   [metabase.util.i18n :refer [tru]]
   [metabase.util.log :as log]
   [toucan2.core :as t2]))

(set! *warn-on-reflection* true)

(defn password-login-allowed?
  "Разрешён ли парольный вход для `username` при настройках `cfg`."
  ([username] (password-login-allowed? (era.config/config) username))
  ([cfg username]
   (or (not (era.config/configured? cfg))
       (and (:password-login? cfg)
            (some? (:local-admin-email cfg))
            (= (:local-admin-email cfg) (some-> username str/trim str/lower-case))))))

(defn check-password-login!
  "Бросает 401, если парольный вход для `username` запрещён."
  [username]
  (when-not (password-login-allowed? username)
    (log/warnf "ERA Guardian: парольный вход для %s запрещён" username)
    (throw (ex-info (tru "Password sign-in is disabled. Sign in with ERA Guardian.")
                    {:status-code 401
                     :errors      {:password (tru "Password sign-in is disabled. Sign in with ERA Guardian.")}}))))

(defn- disabled! [log-msg msg]
  (log/warn log-msg)
  (throw (ex-info msg {:status-code 403
                       :message     msg
                       :errors      {:_error msg}})))

(defn check-google-login!
  "Бросает 403, если настроен вход через ERA Guardian: вход через Google в обход Guardian закрыт для всех."
  []
  (when (era.config/configured?)
    (disabled! "ERA Guardian: попытка входа через Google отклонена"
               (tru "Google sign-in is disabled. Sign in with ERA Guardian."))))

(defn check-slack-sso-login!
  "Бросает 403, если настроен вход через ERA Guardian: вход через Slack Connect (режим SSO) закрыт для всех.
  Привязка Slack к уже вошедшему пользователю (режим link-only) не создаёт сессию и не затрагивается."
  []
  (when (era.config/configured?)
    (disabled! "ERA Guardian: попытка входа через Slack Connect отклонена"
               (tru "Slack sign-in is disabled. Sign in with ERA Guardian."))))

(defn password-reset-allowed?
  "Можно ли задать пароль по ссылке сброса или приглашения пользователю `user-id`.
  Пока Guardian не настроен - всем; когда настроен - только аварийному администратору."
  [user-id]
  (or (not (era.config/configured?))
      (nil? user-id)
      (password-login-allowed? (t2/select-one-fn :email :model/User :id user-id))))

(defn check-password-reset!
  "Бросает 403, если задать пароль по ссылке сброса или приглашения пользователю `user-id` нельзя:
  иначе ссылка выдала бы сессию в обход ERA Guardian."
  [user-id]
  (when-not (password-reset-allowed? user-id)
    (log/warnf "ERA Guardian: сброс пароля по ссылке для пользователя %s запрещён" user-id)
    (let [msg (tru "Password reset is disabled. Sign in with ERA Guardian.")]
      (throw (ex-info msg {:status-code 403
                           :errors      {:password msg}})))))
