// ERA Analyst: шрифт Inter (SIL OFL 1.1, resources/frontend_client/app/assets/fonts/Inter-OFL.txt).
// Metabase OSS подключает только Lato; Inter задаём через переменную --mb-default-font-family.
// Селектор html:root сильнее, чем :root из глобальных стилей Metabase.
import { getSitePath } from "metabase/utils/dom";

const STYLE_ID = "era-analyst-font";

export function installEraFont() {
  if (typeof document === "undefined" || document.getElementById(STYLE_ID)) {
    return;
  }
  const base = getSitePath().replace(/\/+$/, "");
  const style = document.createElement("style");
  style.id = STYLE_ID;
  // CSP Metabase (style-src с nonce): без nonce браузер не применит стиль
  if (window.MetabaseNonce) {
    style.nonce = window.MetabaseNonce;
  }
  style.textContent = `
@font-face {
  font-family: Inter;
  font-style: normal;
  font-weight: 100 900;
  font-display: swap;
  src: url("${base}/app/assets/fonts/Inter.woff2") format("woff2");
}
html:root {
  --mb-default-font-family: Inter, system-ui, sans-serif;
}
`;
  document.head.appendChild(style);
}
