// ERA Analyst: кнопка «Войти через ERA Guardian» и сообщения об ошибках входа.
import { useEffect } from "react";
import { t } from "ttag";

import type { AuthProviderButtonProps } from "metabase/plugins/types";

import { isEraAutoRedirect, isEraPasswordLoginEnabled } from "../settings";
import { getEraGuardianLoginUrl } from "../urls";

import S from "./EraAuthLayout.module.css";

export function getEraLoginMessage(
  code: string | null,
): { kind: "error" | "info"; text: string } | null {
  switch (code) {
    case null:
    case "":
      return null;
    case "logged_out":
      return { kind: "info", text: t`You have signed out of ERA Analyst.` };
    case "no_access":
      return {
        kind: "error",
        text: t`Your ERA Guardian account is not a member of any ERA Analyst group. Ask your administrator for access.`,
      };
    case "invalid_state":
      return {
        kind: "error",
        text: t`The sign-in session has expired or was interrupted. Please sign in again.`,
      };
    case "invalid_token":
      return {
        kind: "error",
        text: t`The response from ERA Guardian could not be verified. Please sign in again.`,
      };
    case "idp_error":
      return { kind: "error", text: t`ERA Guardian did not complete the sign-in.` };
    case "email_missing":
      return {
        kind: "error",
        text: t`Your ERA Guardian account has no email address. Ask your administrator to add it.`,
      };
    case "config":
      return {
        kind: "error",
        text: t`Sign-in with ERA Guardian is not configured. Contact your administrator.`,
      };
    default:
      return {
        kind: "error",
        text: t`Sign-in failed. Contact your administrator.`,
      };
  }
}

function currentMessageCode(): string | null {
  const params = new URLSearchParams(window.location.search);
  if (params.has("era_error")) {
    return params.get("era_error");
  }
  return params.has("logged_out") ? "logged_out" : null;
}

export function EraGuardianButton({ redirectUrl }: AuthProviderButtonProps) {
  const code = currentMessageCode();
  const message = getEraLoginMessage(code);
  const href = getEraGuardianLoginUrl(redirectUrl);

  useEffect(() => {
    // Как у остальных компонентов ERA: без ошибок и аварийного входа сразу уходим в Guardian.
    if (!code && isEraAutoRedirect() && !isEraPasswordLoginEnabled()) {
      window.location.replace(href);
    }
  }, [code, href]);

  return (
    <div className={S.provider}>
      {message && (
        <div
          className={message.kind === "error" ? S.alertError : S.alertInfo}
          role={message.kind === "error" ? "alert" : "status"}
          data-testid="era-login-message"
        >
          {message.text}
        </div>
      )}
      <a className={S.button} href={href} data-testid="era-guardian-button">
        <span>{t`Sign in with ERA Guardian`}</span>
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <path d="M5 12h14M13 6l6 6-6 6" />
        </svg>
      </a>
    </div>
  );
}
