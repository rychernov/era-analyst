// ERA Analyst: знак и логотип по системе логотипов ERA (branding/make-logo.py).
import { useColorScheme } from "metabase/ui";

import logoDark from "../assets/logo-analyst-dark.svg";
import logoLight from "../assets/logo-analyst-light.svg";
import markDark from "../assets/mark-analyst-dark.svg";
import markLight from "../assets/mark-analyst-light.svg";

const APP_NAME = "ERA Analyst";

interface EraMarkProps {
  width?: number;
  height?: number;
  dark?: boolean;
}

/** Квадратный знак: подставляется вместо LogoIcon Metabase (навбар, «О программе», мастер настройки). */
export function EraMark({ width, height = 32, dark }: EraMarkProps) {
  const { resolvedColorScheme } = useColorScheme();
  const isDark = dark || resolvedColorScheme === "dark";
  const size = width ?? height;
  return (
    <img
      src={isDark ? markDark : markLight}
      width={size}
      height={size}
      alt={APP_NAME}
      data-testid="main-logo"
      style={{ display: "block", flex: "none" }}
    />
  );
}

/** Логотип со словесной частью «ERA Analyst» (194x42 при высоте 42). */
export function EraWordmark({
  height = 42,
  className,
}: {
  height?: number;
  className?: string;
}) {
  const { resolvedColorScheme } = useColorScheme();
  return (
    <img
      className={className}
      src={resolvedColorScheme === "dark" ? logoDark : logoLight}
      height={height}
      width={Math.round((194 / 42) * height)}
      alt={APP_NAME}
      data-testid="era-analyst-logo"
      style={{ display: "block", flex: "none" }}
    />
  );
}
