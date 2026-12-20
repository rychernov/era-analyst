// ERA Analyst: страница входа в стиле страниц входа ERA (как ERA Guardian 0.8.0):
// слева логотип, описание, «Powered by Metabase» и форма, справа иллюстрация на точечном фоне.
import type { ReactNode } from "react";
import { t } from "ttag";

import { useColorScheme } from "metabase/ui";

import artDark from "../assets/art-analyst-dark.svg";
import artLight from "../assets/art-analyst-light.svg";

import S from "./EraAuthLayout.module.css";
import { EraWordmark } from "./EraLogo";
import { EraLicenseNotice, PoweredByMetabase } from "./PoweredByMetabase";

export function EraAuthLayout({ children }: { children?: ReactNode }) {
  const { resolvedColorScheme, toggleColorScheme } = useColorScheme();
  const isDark = resolvedColorScheme === "dark";
  const toggleLabel = isDark ? t`Light theme` : t`Dark theme`;

  return (
    <div className={S.main} data-testid="login-page" data-era-theme={resolvedColorScheme}>
      <section className={S.panel}>
        <div className={S.top}>
          <button
            type="button"
            className={S.toggle}
            onClick={toggleColorScheme}
            aria-label={toggleLabel}
            title={toggleLabel}
          >
            {isDark ? (
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M17 12a5 5 0 1 1-10 0 5 5 0 1 1 10 0M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5M19 5l-1.5 1.5M5 19l1.5-1.5M19 19l-1.5-1.5" />
              </svg>
            ) : (
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M21 14A9.3 9.3 0 0 1 10 3 9.2 9.2 0 1 0 21 14Z" />
              </svg>
            )}
            <span>{toggleLabel}</span>
          </button>
        </div>
        <article className={S.card}>
          <div className={S.brand}>
            <EraWordmark className={S.logo} />
            <div className={S.desc}>{t`Analytics and reports for ERA processes`}</div>
            <PoweredByMetabase className={S.by} />
          </div>
          <div className={S.content}>{children}</div>
        </article>
        <footer className={S.footer}>
          <EraLicenseNotice className={S.license} />
        </footer>
      </section>
      <aside className={S.art} aria-hidden="true">
        <img src={isDark ? artDark : artLight} alt="" />
      </aside>
    </div>
  );
}
