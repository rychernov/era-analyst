#!/usr/bin/env bash
# ERA Analyst: применение изменений ERA к чистому дереву Metabase OSS.
#   patches/apply.sh <каталог исходников Metabase> [тег]
# 1. Проверяет, что дерево находится на ожидаемом теге (SHA коммита) и не изменено.
# 2. Копирует overlay/ (новые файлы ERA: era_guardian, модуль metabase/era, ассеты).
# 3. Применяет patches/*.patch по порядку (git apply --3way не используется: конфликт = остановка).
# 4. Добавляет русские строки из i18n/era-analyst.ru.po в locales/ru.po без дублей.
# Каталог enterprise/ не используется и не изменяется.
set -euo pipefail

HERE="$(cd "$(dirname "$0")/.." && pwd)"
SRC="${1:?Укажите каталог исходников Metabase}"
TAG="${2:-v0.64.13}"
# SHA коммита тега v0.64.13. При переносе на новый тег передайте тег и EXPECTED_SHA.
EXPECTED_SHA="${EXPECTED_SHA:-caf92aee2ba979b60103bf496c32a26ef75331ad}"

cd "$SRC"
actual="$(git rev-parse HEAD)"
if [ "$actual" != "$EXPECTED_SHA" ]; then
  echo "Ожидался коммит $EXPECTED_SHA ($TAG), а HEAD=$actual" >&2
  exit 1
fi
if [ -n "$(git status --porcelain --untracked-files=no)" ]; then
  echo "Дерево $SRC изменено, нужен чистый checkout $TAG" >&2
  exit 1
fi

echo "== overlay"
cp -a "$HERE/overlay/." "$SRC/"

echo "== patches"
for p in "$HERE"/patches/[0-9]*.patch; do
  echo "   $(basename "$p")"
  git apply --check "$p"
  git apply "$p"
done

echo "== i18n"
python3 - "$HERE/i18n/era-analyst.ru.po" "$SRC/locales/ru.po" "$HERE" <<'PY'
import os, re, sys
src, dst, here = sys.argv[1:4]
entry = re.compile(r'^msgid "(.*)"\nmsgstr "(.*)"$', re.M)
have = set(m.group(1) for m in re.finditer(r'^msgid "(.*)"$', open(dst, encoding="utf-8").read(), re.M))
add = [(i, s) for i, s in entry.findall(open(src, encoding="utf-8").read()) if i and i not in have]

# Сборка Metabase делит строки на фронтенд (ru.json) и бэкенд (edn) по ссылкам «#: путь»,
# поэтому каждой строке нужна ссылка на файл, где она используется: ищем её в overlay/ и в
# добавленных строках патчей.
corpus = []
for root, _, files in os.walk(os.path.join(here, "overlay")):
    for name in files:
        if name.endswith((".clj", ".cljc", ".ts", ".tsx", ".js", ".jsx")):
            path = os.path.join(root, name)
            corpus.append((os.path.relpath(path, os.path.join(here, "overlay")),
                           open(path, encoding="utf-8").read()))
for name in sorted(os.listdir(os.path.join(here, "patches"))):
    if name.endswith(".patch"):
        target, buf = None, {}
        for line in open(os.path.join(here, "patches", name), encoding="utf-8"):
            if line.startswith("+++ b/"):
                target = line[6:].strip()
            elif line.startswith("+") and target:
                buf[target] = buf.get(target, "") + line[1:]
        corpus.extend(buf.items())

def refs(msgid):
    text = msgid.replace('\\"', '"')
    parts = [p for p in re.split(r"\{\d+\}", text) if p]
    return sorted({path for path, body in corpus if all(p in body for p in parts)})

missing = []
with open(dst, "a", encoding="utf-8") as f:
    f.write("\n# ERA Analyst\n")
    for i, s in add:
        r = refs(i)
        if not r:
            missing.append(i)
        f.write("\n" + "".join(f"#: {p}\n" for p in r) + f'msgid "{i}"\nmsgstr "{s}"\n')
print(f"   добавлено строк: {len(add)}")
if missing:
    print("   ВНИМАНИЕ: строки не найдены в исходниках (перевод не попадёт в сборку):", file=sys.stderr)
    for i in missing:
        print(f"     {i}", file=sys.stderr)
PY

if git status --porcelain | grep '^.. enterprise/' >/dev/null; then
  echo "Изменения в enterprise/ недопустимы" >&2
  exit 1
fi
echo "Готово: ERA Analyst поверх $TAG"
