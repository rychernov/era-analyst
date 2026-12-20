// ERA Analyst: публичные флаги входа через ERA Guardian (backend: metabase.era-guardian.settings).
import MetabaseSettings from "metabase/utils/settings";

type EraSettingKey =
  | "era-guardian-enabled"
  | "era-guardian-auto-redirect"
  | "era-password-login-enabled"
  | "era-source-url"
  | "era-hide-upsells";

function get(key: EraSettingKey): unknown {
  // Ключи ERA не входят в типы настроек Metabase, поэтому обращаемся через unknown.
  return (MetabaseSettings.get as (k: string) => unknown)(key);
}

export const isEraGuardianEnabled = () => get("era-guardian-enabled") === true;
export const isEraAutoRedirect = () => get("era-guardian-auto-redirect") === true;
export const isEraPasswordLoginEnabled = () =>
  get("era-password-login-enabled") !== false;
export const getEraSourceUrl = (): string | null => {
  const value = get("era-source-url");
  return typeof value === "string" && value.length > 0 ? value : null;
};
// Реклама платных функций Metabase скрыта (MB_ERA_HIDE_UPSELLS=true). При false - штатная OSS.
export const isEraUpsellsHidden = () => get("era-hide-upsells") === true;
