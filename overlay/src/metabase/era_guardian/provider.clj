(ns metabase.era-guardian.provider
  "Провайдер входа `:provider/era-guardian` в OSS-фреймворке auth-identity Metabase.

  Код авторизации обменивается, а ID-токен проверяется в [[metabase.era-guardian.api]]; сюда приходят
  уже проверенные утверждения (`:claims`). Провайдер решает, пускать ли пользователя (есть ли у него
  группа из маппинга), готовит данные пользователя для создания/обновления и синхронизирует группы."
  (:require
   [clojure.string :as str]
   [metabase.auth-identity.core :as auth-identity]
   [metabase.era-guardian.config :as era.config]
   [metabase.era-guardian.current-user :as era.current-user]
   [metabase.era-guardian.groups :as era.groups]
   [metabase.util.i18n :refer [deferred-tru]]
   [metabase.util.log :as log]
   [methodical.core :as methodical]))

(set! *warn-on-reflection* true)

(def provider-name
  "Имя провайдера в auth_identity.provider и core_user.sso_source."
  "era-guardian")

(auth-identity/derive! :provider/era-guardian :metabase.auth-identity.provider/provider)
(auth-identity/derive! :provider/era-guardian :metabase.auth-identity.provider/create-user-if-not-exists)

(defn- claim-str [claims k]
  (let [v (get claims k)]
    (when (and (string? v) (not (str/blank? v)))
      (str/trim v))))

(defn user-data
  "Данные пользователя Metabase из утверждений ID-токена."
  [claims]
  (let [email (some-> (claim-str claims "email") str/lower-case)]
    {:email      email
     :first_name (or (claim-str claims "given_name")
                     (claim-str claims "preferred_username"))
     :last_name  (claim-str claims "family_name")
     :sso_source :era-guardian}))

(defn check-access
  "Решение о входе по утверждениям и настройкам. Возвращает {:ok? true :targets ...} или
  {:ok? false :error <keyword>}."
  [cfg claims]
  (let [mappings (era.config/group-mappings cfg)
        {:keys [email]} (user-data claims)]
    (cond
      (empty? mappings)
      {:ok? false :error :config}

      (not email)
      {:ok? false :error :email-missing}

      :else
      (let [groups (era.groups/claim-groups claims (:groups-claim cfg))
            {:keys [targets matched]} (era.groups/resolve-targets mappings groups)]
        (if (seq targets)
          {:ok? true :targets targets :matched matched :mappings mappings}
          {:ok? false :error :no-access})))))

(methodical/defmethod auth-identity/authenticate :provider/era-guardian
  [_provider {:keys [claims] :as _request}]
  (let [cfg    (era.config/config)
        result (check-access cfg claims)]
    (if (:ok? result)
      {:success?    true
       :user-data   (user-data claims)
       :provider-id (get claims "sub")
       :claims      claims}
      (do
        (log/warnf "ERA Guardian: вход отклонён для %s (sub=%s): %s"
                   (get claims "email") (get claims "sub") (name (:error result)))
        {:success? false
         :error    (:error result)
         :message  (deferred-tru "Access to ERA Analyst is denied.")}))))

(methodical/defmethod auth-identity/login! :after :provider/era-guardian
  [_provider {:keys [user claims] :as result}]
  (when (and (true? (:success? result)) user)
    (let [cfg (era.config/config)
          {:keys [ok? targets mappings]} (check-access cfg claims)]
      (when ok?
        (era.groups/sync-user-groups! (:id user) mappings targets)
        ;; логин ERA Guardian для переменной {{era_user_login}} (0.12.0)
        (era.current-user/save-login! (:id user) claims))))
  result)
