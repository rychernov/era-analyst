// ERA Analyst: вход через Google закрыт, когда настроен вход через ERA Guardian.
// Сервер отклоняет POST /api/session/google_auth с 403 (metabase.era-guardian.password), а эта
// страница заменяет форму настройки Google, чтобы администратор видел причину.
import { t } from "ttag";

import { SettingsPageWrapper } from "metabase/settings-components";
import { Alert, Icon, Text } from "metabase/ui";

export const getEraGoogleDisabledText = () =>
  t`Google sign-in is disabled in ERA Analyst: users sign in with ERA Guardian. The server rejects Google sign-in attempts even if Google settings were saved earlier.`;

export function EraGoogleAuthDisabled() {
  return (
    <SettingsPageWrapper title={t`Sign in with Google`}>
      <Alert
        data-testid="era-google-disabled"
        icon={<Icon name="lock" />}
        title={t`Google sign-in is disabled`}
        variant="light"
      >
        <Text>{getEraGoogleDisabledText()}</Text>
      </Alert>
    </SettingsPageWrapper>
  );
}
