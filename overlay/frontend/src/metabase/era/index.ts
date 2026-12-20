// ERA Analyst: регистрация брендинга и входа через ERA Guardian в штатных плагин-слотах OSS-фронтенда.
// Код white-label из enterprise/ не используется: только публичные слоты metabase/plugins.
import { t } from "ttag";

import {
  PLUGIN_AUTH_PROVIDERS,
  PLUGIN_IS_PASSWORD_USER,
  PLUGIN_LOGO_ICON_COMPONENTS,
  PLUGIN_SELECTORS,
} from "metabase/plugins";

import { EraGuardianButton } from "./components/EraGuardianButton";
import { EraMark } from "./components/EraLogo";
import { installEraFont } from "./font";
import { isEraGuardianEnabled, isEraPasswordLoginEnabled } from "./settings";

export const ERA_APPLICATION_NAME = "ERA Analyst";

installEraFont();

PLUGIN_SELECTORS.getApplicationName = () => ERA_APPLICATION_NAME;
PLUGIN_SELECTORS.getLoadingMessageFactory = () => (isSlow?: boolean) =>
  isSlow ? t`Still working on the results...` : t`ERA Analyst is loading data...`;

PLUGIN_LOGO_ICON_COMPONENTS.unshift(EraMark);

PLUGIN_AUTH_PROVIDERS.providers.push((providers) => {
  if (!isEraGuardianEnabled()) {
    return providers;
  }
  const eraProvider = { name: "era-guardian", Button: EraGuardianButton };
  // Вход через Google закрыт на сервере (403), поэтому кнопку Google не показываем.
  const rest = providers.filter(
    (provider) =>
      provider.name !== "google" &&
      (isEraPasswordLoginEnabled() || provider.name !== "password"),
  );
  return [eraProvider, ...rest];
});

PLUGIN_IS_PASSWORD_USER.push((user) => user.sso_source !== "era-guardian");
