// ERA Analyst: адреса входа и выхода через ERA Guardian (backend: metabase.era-guardian.api).
import { getSitePath } from "metabase/utils/dom";

const base = () => `${getSitePath().replace(/\/+$/, "")}/auth/sso/era-guardian`;

export function getEraGuardianLoginUrl(redirectUrl?: string): string {
  return redirectUrl
    ? `${base()}?redirect=${encodeURIComponent(redirectUrl)}`
    : base();
}

export function getEraGuardianLogoutUrl(): string {
  return `${base()}/logout`;
}
