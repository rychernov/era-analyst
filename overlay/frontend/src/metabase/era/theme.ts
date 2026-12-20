// ERA Analyst: акцентный цвет по брендбуку ERA 2.0.2 (группа Intelligence & Observability, Blue).
// Подмешивается в тему Metabase поверх базовых цветов (ui/colors/derive-theme.ts). Оттенки hover,
// фоны и рамки Metabase выводит из brand через color-mix, поэтому для акцента задаём только brand и focus.
// Палитра графиков (accent0..7) и цвет metabase-brand не меняются.
//
// Шапка админки: вместо штатного фиолетового (octopus) - синий ERA. На шапке белый текст, поэтому
// фон и выделенный пункт подобраны с контрастом не ниже WCAG AA 4.5:1 к #FFFFFF:
//   светлая тема: фон #2563EB (5.17:1), ховер/активный пункт #1D4ED8 (6.70:1);
//   тёмная тема:  фон #1D4ED8 (6.70:1), ховер/активный пункт #1E40AF (8.72:1).
// navbar-admin-secondary - фон наведения в дереве прав доступа (там тёмный текст, а не белый).
import type { ResolvedColorScheme } from "metabase/utils/color-scheme";

export const ERA_ANALYST_BRAND = {
  light: {
    brand: "#2563EB",
    focus: "#BFDBFE",
    navbar: "#2563EB",
    navbarInverse: "#1D4ED8",
    navbarSecondary: "#93C5FD",
  },
  dark: {
    brand: "#3B82F6",
    focus: "#1E3A8A",
    navbar: "#1D4ED8",
    navbarInverse: "#1E40AF",
    navbarSecondary: "#3B82F6",
  },
} as const;

export function getEraBrandColors(
  colorScheme: ResolvedColorScheme,
): Record<string, string> {
  const c = ERA_ANALYST_BRAND[colorScheme === "dark" ? "dark" : "light"];
  return {
    brand: c.brand,
    focus: c.focus,
    // текущие ключи шапки админки
    "navbar-admin": c.navbar,
    "navbar-admin-inverse": c.navbarInverse,
    "navbar-admin-secondary": c.navbarSecondary,
    // устаревшие ключи с тем же смыслом (ещё встречаются в коде Metabase)
    "admin-navbar": c.navbar,
    "admin-navbar-inverse": c.navbarInverse,
    "admin-navbar-secondary": c.navbarSecondary,
  };
}
