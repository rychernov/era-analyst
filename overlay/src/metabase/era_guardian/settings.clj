(ns metabase.era-guardian.settings
  "Публичные флаги для фронтенда. Значения берутся из окружения, изменить их через интерфейс нельзя."
  (:require
   [metabase.era-guardian.config :as era.config]
   [metabase.settings.core :refer [defsetting]]
   [metabase.util.i18n :refer [deferred-tru]]))

(defsetting era-guardian-enabled
  (deferred-tru "Is sign-in with ERA Guardian configured?")
  :type       :boolean
  :visibility :public
  :export?    false
  :setter     :none
  :getter     (fn [] (era.config/configured?)))

(defsetting era-guardian-auto-redirect
  (deferred-tru "Redirect to ERA Guardian automatically from the sign-in page?")
  :type       :boolean
  :visibility :public
  :export?    false
  :setter     :none
  :getter     (fn [] (let [cfg (era.config/config)]
                       (and (era.config/configured? cfg) (:auto-redirect? cfg)))))

(defsetting era-password-login-enabled
  (deferred-tru "Is the emergency password sign-in for the local administrator enabled?")
  :type       :boolean
  :visibility :public
  :export?    false
  :setter     :none
  :getter     (fn [] (or (:password-login? (era.config/config))
                         (not (era.config/configured?)))))

(defsetting era-source-url
  (deferred-tru "Where users of this service can get the modified source code (AGPL-3.0 section 13).")
  :type       :string
  :visibility :public
  :export?    false
  :encryption :no
  :setter     :none
  :getter     (fn [] (:source-url (era.config/config))))

(defsetting era-hide-upsells
  (deferred-tru "Hide advertising of paid Metabase features?")
  :type       :boolean
  :visibility :public
  :export?    false
  :setter     :none
  :getter     (fn [] (boolean (:hide-upsells? (era.config/config)))))

(defsetting era-version
  (deferred-tru "ERA Analyst version (the ERA stand version, from MB_ERA_VERSION at startup).")
  :type       :string
  :visibility :public
  :export?    false
  :encryption :no
  :setter     :none
  :getter     (fn [] (era.config/era-version)))
