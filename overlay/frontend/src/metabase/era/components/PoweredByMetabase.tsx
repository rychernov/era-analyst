// ERA Analyst: «Powered by Metabase» — ERA Analyst основан на Metabase OSS и не скрывает этого.
import { t } from "ttag";

import { ExternalLink } from "metabase/common/components/ExternalLink";

import { getEraSourceUrl } from "../settings";

export function PoweredByMetabase({ className }: { className?: string }) {
  return (
    <span className={className} data-testid="era-powered-by">
      {/* eslint-disable-next-line metabase/no-literal-metabase-strings -- указание на исходный проект */}
      {t`Powered by Metabase`}
    </span>
  );
}

/** Сведения о лицензии и исходниках (AGPL-3.0, §13) для «О программе» и настроек. */
export function EraLicenseNotice({ className }: { className?: string }) {
  const sourceUrl = getEraSourceUrl();
  return (
    <span className={className} data-testid="era-license-notice">
      {/* eslint-disable-next-line metabase/no-literal-metabase-strings -- указание на исходный проект */}
      {t`ERA Analyst is a modified version of Metabase OSS, licensed under AGPL-3.0.`}{" "}
      {sourceUrl ? (
        <ExternalLink href={sourceUrl}>{t`Source code`}</ExternalLink>
      ) : (
        <ExternalLink href="https://github.com/metabase/metabase">{t`Metabase source code`}</ExternalLink>
      )}
    </span>
  );
}
