#!/usr/bin/env bash
# ERA Analyst: сборка образа era-analyst из исходников Metabase OSS (тег v0.64.13) с изменениями ERA.
#   analyst/build.sh [тег образа]          по умолчанию era-analyst:<VERSION стенда>
#   analyst/build.sh --fingerprint         отпечаток исходников (метка образа era.analyst.source)
# Переменные:
#   ERA_ANALYST_SRC         рабочий клон Metabase (по умолчанию ~/.cache/era-analyst/metabase)
#   ERA_ANALYST_MB_TAG      тег Metabase (v0.64.13); при переносе на 64.x задайте и EXPECTED_SHA
#   ERA_ANALYST_SKIP_TESTS  1 - не запускать unit-тесты era-guardian
#   ERA_ANALYST_BUILD_MEM   лимит памяти сборочного контейнера (6g), ERA_ANALYST_BUILD_CPUS (6)
# Сборка идёт в контейнере era-analyst-builder:0.64 (analyst/builder/Dockerfile), кэши Maven, gitlibs
# и bun - в томах era-analyst-m2, era-analyst-gitlibs, era-analyst-bun. Нужно около 6 ГБ памяти
# и 15 ГБ диска; на сервере проверки с работающим стеком первая сборка ~14 мин, повторная ~6 мин.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
MB_TAG="${ERA_ANALYST_MB_TAG:-v0.64.13}"

# Отпечаток исходников образа: всё, из чего он собирается (не e2e, документация и публикация).
# era-stack.sh build сравнивает его с меткой уже собранного образа, чтобы один тег не означал
# разные образы (0.12.0).
fingerprint() {
  (cd "$HERE" && find Dockerfile build.sh builder overlay patches i18n branding -type f -print0 \
     | LC_ALL=C sort -z | xargs -0 sha256sum && echo "metabase $MB_TAG") | sha256sum | cut -c1-16
}
if [ "${1:-}" = "--fingerprint" ]; then
  fingerprint
  exit 0
fi

# Тег по умолчанию - версия стенда (файл VERSION в корне репозитория). На содержимое образа он не
# влияет и в отпечаток не входит: тот же образ можно перетегировать для GA без пересборки.
ERA_VERSION_FILE="$HERE/../../VERSION"
IMAGE="${1:-era-analyst:$(tr -d '[:space:]' < "$ERA_VERSION_FILE")}"
SRC="${ERA_ANALYST_SRC:-$HOME/.cache/era-analyst/metabase}"
BUILDER=era-analyst-builder:0.64
log() { echo "[analyst-build] $*"; }

if [ ! -d "$SRC/.git" ]; then
  log "клон Metabase $MB_TAG -> $SRC"
  mkdir -p "$(dirname "$SRC")"
  git clone -q --depth 1 --branch "$MB_TAG" https://github.com/metabase/metabase.git "$SRC"
fi

docker image inspect "$BUILDER" >/dev/null 2>&1 || docker build -t "$BUILDER" "$HERE/builder"

run() {
  docker run --rm --name era-analyst-build \
    --memory "${ERA_ANALYST_BUILD_MEM:-6g}" --memory-swap 8g --cpus "${ERA_ANALYST_BUILD_CPUS:-6}" \
    -v "$SRC:/src" -v "$HERE:/era:ro" -v era-analyst-m2:/root/.m2 -v era-analyst-gitlibs:/root/.gitlibs \
    -v era-analyst-bun:/root/.bun/install/cache \
    -e INTERACTIVE=false -e CI=true -e MB_EDITION=oss -e NODE_OPTIONS=--max-old-space-size=4096 \
    "$BUILDER" bash -lc "$1"
}

# Файлы сборки принадлежат root контейнера, поэтому чистка дерева и наложение изменений - тоже в нём.
log "чистое дерево $MB_TAG и изменения ERA (node_modules и кэши сборки сохраняются)"
run "git reset -q --hard && git clean -q -fd && /era/patches/apply.sh /src $MB_TAG"

if [ "${ERA_ANALYST_SKIP_TESTS:-}" != 1 ]; then
  log "unit-тесты era-guardian"
  run "clojure -X:dev:test :only '[metabase.era-guardian.tokens-test metabase.era-guardian.flow-test metabase.era-guardian.current-user-test metabase.era-guardian.version-test]'"
fi

log "сборка metabase.jar (OSS)"
run "bun install --frozen-lockfile && bin/build.sh :version $MB_TAG"

JAR="$SRC/target/uberjar/metabase.jar"
python3 - "$JAR" <<'PY'
import sys, zipfile
names = zipfile.ZipFile(sys.argv[1]).namelist()
ee = [n for n in names if n.startswith("metabase_enterprise/")]
era = [n for n in names if n.startswith("metabase/era_guardian/")]
if ee:
    sys.exit(f"[analyst-build] ОШИБКА: в metabase.jar есть metabase_enterprise ({len(ee)} файлов)")
if not era:
    sys.exit("[analyst-build] ОШИБКА: в metabase.jar нет metabase/era_guardian")
print(f"[analyst-build] metabase.jar: {len(names)} файлов, metabase_enterprise - 0, era_guardian - {len(era)}")
PY

CTX=$(mktemp -d)
trap 'rm -rf "$CTX"' EXIT
cp "$JAR" "$SRC/bin/docker/run_metabase.sh" "$SRC/bin/docker/blocked.certs" \
   "$SRC/bin/docker/DigiCertGlobalRootG2.crt.pem" "$HERE/Dockerfile" "$CTX/"
cp "$SRC/LICENSE.txt" "$SRC/LICENSE-AGPL.txt" "$CTX/"
log "образ $IMAGE"
docker build -q -t "$IMAGE" --build-arg GIT_COMMIT_SHA="$(git -C "$SRC" rev-parse HEAD)" \
  --label era.analyst.source="$(fingerprint)" "$CTX" >/dev/null
log "готово: $IMAGE"
