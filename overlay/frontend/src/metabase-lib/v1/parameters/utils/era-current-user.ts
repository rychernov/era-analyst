/**
 * ERA Analyst: переменные текущего пользователя в SQL-вопросах.
 *
 * Значения `{{era_user_login}}` и `{{era_user_email}}` подставляет сервер
 * (metabase.era-guardian.current-user), поэтому для них не создаются виджеты
 * фильтров и настройки переменных в редакторе SQL.
 */
export const ERA_CURRENT_USER_TAGS = ["era_user_login", "era_user_email"];

export function isEraCurrentUserTag(name: string | null | undefined): boolean {
  return name != null && ERA_CURRENT_USER_TAGS.includes(name);
}

/** Параметр, нацеленный на переменную текущего пользователя (по slug или цели). */
export function isEraCurrentUserParameter(parameter: {
  slug?: string;
  target?: unknown;
}): boolean {
  if (isEraCurrentUserTag(parameter.slug)) {
    return true;
  }
  const target = parameter.target;
  if (Array.isArray(target) && Array.isArray(target[1])) {
    const [kind, name] = target[1];
    return kind === "template-tag" && typeof name === "string"
      ? isEraCurrentUserTag(name)
      : false;
  }
  return false;
}
