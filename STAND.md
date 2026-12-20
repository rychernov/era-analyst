# ERA Analyst 0.13.0

ERA Analyst — сервис аналитики и отчётов по процессам ERA: сборка Metabase OSS v0.64.13 (LTS) из исходников с входом через ERA Guardian (OIDC) и внешним видом по брендбуку ERA 2.0.2. Адрес на стенде — https://analyst.localhost/ (`analyst.<ERA_DOMAIN>`).

## Лицензия и исходный код

- Код Metabase OSS и этого форка распространяется по лицензии AGPL-3.0 (файлы `LICENSE.txt` и `LICENSE-AGPL.txt` Metabase лежат в образе в `/app/licenses/`). Изменения ERA (каталоги `overlay/`, `patches/`, `i18n/`, `branding/` и сценарии сборки) — тоже AGPL-3.0.
- AGPL-3.0 §13: пользователям, которые работают с изменённой версией по сети, должен быть доступен её исходный код. Исходный код = тег `v0.64.13` из https://github.com/metabase/metabase плюс этот каталог (`patches/apply.sh` воспроизводит дерево). Этот каталог публикуется снимком в открытый репозиторий https://github.com/rychernov/era-analyst под тем же тегом, что выпуск стенда (0.11.0 — https://github.com/rychernov/era-analyst/tree/v0.11.0), он открывается без входа в GitHub. Ссылка «Исходный код» на странице входа и в окне «О ERA Analyst» ведёт туда, адрес — параметр `ERA_ANALYST_SOURCE_URL` в `era.env`. Публикация — раздел «Публикация исходного кода» ниже.
- Каталог `enterprise/` Metabase не используется: из него не скопировано ни строчки, сборка идёт с `MB_EDITION=oss`, а `build.sh` останавливается с ошибкой, если в `metabase.jar` попал хотя бы один файл `metabase_enterprise/` (в собранном jar — 0 таких файлов, 157 файлов `metabase/era_guardian/`). Вход через ERA Guardian написан заново в AGPL-части (`metabase.era-guardian`) поверх OSS-механизма `auth-identity`, а не на основе SSO из enterprise; white-label из enterprise не используется — тема ERA сделана во фронтенде OSS.
- Лицензионные уведомления, копирайты Metabase и надпись «Powered by Metabase» сохранены: на странице входа, в левом меню настроек администратора и в окне «О ERA Analyst» (там же «Metabase — товарный знак Metabase, Inc»). Слова «Powered by Metabase» не переводятся, как «Powered by Keycloak» у Guardian.
- Шрифт Inter (`overlay/resources/frontend_client/app/assets/fonts/Inter.woff2`) — SIL Open Font License 1.1, текст лицензии рядом (`Inter-OFL.txt`).

## Из чего состоит каталог

| Путь | Что это |
|---|---|
| `patches/0001…0009-*.patch` | изменения файлов Metabase: маршруты `/auth/sso/era-guardian`, выключатель парольного входа, имя приложения, модуль ERA во фронтенде и выход, фирменный цвет, страница входа, логотип навбара, «Powered by Metabase», тема на странице входа без сеанса |
| `patches/0010…0013-*.patch` (0.11.0-rc2) | закрытые пути входа мимо Guardian (Google, сброс пароля по ссылке, Slack Connect SSO), раздел Google в «Аутентификации», скрытие рекламы платных функций, цвета администраторов в «Людях» |
| `patches/0014…0015-*.patch` (0.12.0) | переменные текущего пользователя `{{era_user_login}}` и `{{era_user_email}}` в SQL-вопросах: подстановка на сервере в `substitute-parameters`, без виджетов фильтров (раздел «Текущий пользователь в SQL») |
| `patches/0016-era-version-from-env.patch` (0.13.0) | версия ERA Analyst из окружения (`MB_ERA_VERSION`) в окне «О ERA Analyst» и в диагностике администратора (раздел «Версия ERA Analyst») |
| `patches/apply.sh` | наложение на чистое дерево: проверка SHA тега, копирование `overlay/`, `git apply` патчей по порядку (конфликт — остановка), русские строки из `i18n/` |
| `overlay/src/metabase/era_guardian/` | вход через ERA Guardian (Clojure): настройки из окружения, PKCE, state/nonce, проверка ID-токена и logout-токена, JWKS, маппинг групп, провайдер `auth-identity`, выход |
| `overlay/src/metabase/era_guardian/current_user.clj` (0.12.0) | текущий пользователь в SQL: сохранение логина при входе, подстановка значений, отказы |
| `overlay/frontend/src/metabase-lib/v1/parameters/utils/era-current-user.ts` (0.12.0) | признак зарезервированных переменных для фронтенда (не показывать как фильтры) |
| `overlay/test/metabase/era_guardian/` | unit-тесты (25 тестов, 130 проверок) |
| `overlay/frontend/src/metabase/era/` | тема ERA (цвет Blue #2563EB, шрифт Inter), логотип, страница входа, кнопка «Войти через ERA Guardian», «Powered by Metabase» |
| `overlay/resources/frontend_client/` | favicon, `logo.svg`, `site.webmanifest`, шрифт Inter |
| `i18n/era-analyst.ru.po` | русские строки ERA (английские — исходные строки `t\`…\`` в коде) |
| `branding/` | логотип, знак, иллюстрация и favicon ERA Analyst (SVG) и генераторы `make-logo.py`, `make-art.py` |
| `builder/Dockerfile` | сборочный образ `era-analyst-builder:0.64` как стадия builder Metabase (Node.js 22, Temurin 25 JDK, Clojure CLI, bun), но на Debian 12 |
| `build.sh` | сборка `metabase.jar` и образа `era-analyst:<тег>` (стек берёт тег `ERA_ANALYST_IMAGE_TAG` из `era.env`, без аргумента — версия стенда из `VERSION`) в сборочном контейнере; `--fingerprint` — отпечаток исходников (метка образа `era.analyst.source`) |
| `Dockerfile` | образ выполнения по образцу `bin/docker/Dockerfile` Metabase (Temurin 25 JRE, Alpine) |
| `log4j2.xml` (0.11.0-rc3) | конфигурация журналов: штатный `resources/log4j2.xml` тега v0.64.13 и логгер журнала запросов с фильтром проверок здоровья, раздел «Логи и проверки здоровья» |
| `db-init.sh` | задача `analyst-db-init`: БД `metabase` и роль `analyst_reader` (только чтение БД operaton) |
| `init.py` | задача `analyst-init`: первичная настройка через API Metabase, демо-источник, вопросы и дашборд |
| `e2e/e2e.py` | сквозная проверка на стенде (Playwright) |
| `publish-public.sh`, `public/` | публикация снимка каталога в открытый репозиторий `era-analyst`: README и LICENSE открытого репозитория |

## Сборка

```bash
cd stand
./analyst/build.sh era-analyst:0.13.0   # без аргумента - тег по версии стенда (файл VERSION); ./era-stack.sh build делает это сам, если образа нет
./analyst/build.sh --fingerprint    # отпечаток исходников Analyst (16 символов sha256)
ERA_ANALYST_SKIP_TESTS=1 ./analyst/build.sh   # без unit-тестов
```

`build.sh` клонирует тег `v0.64.13` в `~/.cache/era-analyst/metabase` (каталог — `ERA_ANALYST_SRC`), каждый раз возвращает дерево к чистому тегу (`git reset --hard && git clean -fd`, `node_modules` и кэши остаются), накладывает изменения ERA, запускает unit-тесты `metabase.era-guardian.*`, собирает фронтенд и uberjar (`bin/build.sh`), проверяет jar и собирает образ. Кэши Maven, gitlibs и bun — в томах `era-analyst-m2`, `era-analyst-gitlibs`, `era-analyst-bun`.

На сервере проверки (8 vCPU, 16 ГБ, рядом работает стек) первая сборка заняла около 14 минут, повторная с кэшами — около 6 минут; сборочный контейнер ограничен 6 ГБ памяти (`ERA_ANALYST_BUILD_MEM`) и 6 CPU (`ERA_ANALYST_BUILD_CPUS`), на диске нужно около 15 ГБ (исходники, `node_modules`, кэши). Стек во время сборки не падал: свободной памяти оставалось больше 1 ГБ.

`./era-stack.sh build` кладёт образ в реестр стенда как `127.0.0.1:5000/era/analyst:<тег>` (тег с 0.13.0 — `ERA_ANALYST_IMAGE_TAG` в `era.env`, его берут и `build_analyst` в `era-stack.sh`, и `image` сервиса `analyst` в `stack.yaml`; сейчас `0.13.0-rc1`). Если такого тега нет ни на узле, ни в реестре, а на узле есть образ `era-analyst` с той же меткой `era.analyst.source`, `build` ставит ему новый тег без пересборки (раньше это делалось вручную, `docker tag`). Выпуск 0.12.0 — тот же образ, что rc1 и rc2 (отпечаток `dd8d2bdf7297efd7`), под тегом `0.12.0-ga`; тег `0.12.0-rc1` в реестре остаётся. Тег по умолчанию в `build.sh` и `ERA_ANALYST_VERSION` в `Dockerfile` остались `0.12.0-rc1`: оба файла входят в отпечаток, и их правка дала бы новый отпечаток, то есть другой образ. Выпуск 0.11.0 — тот же образ, что rc2 и rc3 (digest `sha256:8002ea904e50…`), под тегом `0.11.0-ga`: тег `0.11.0` занят образом rc1, и на узле, где ставили rc1, `build` с этим тегом не собрал бы новый образ.

С 0.12.0 тег образа неизменяем и это проверяется автоматически. Образ несёт метку `era.analyst.source` — отпечаток исходников (`build.sh --fingerprint`: `Dockerfile`, `build.sh`, `builder/`, `overlay/`, `patches/`, `i18n/`, `branding/` и тег Metabase), а `build` перед сборкой:

- образ с этим тегом есть на узле и метка совпадает — не пересобирает; метка другая или её нет — останавливается с ошибкой «собран из других исходников Analyst … задайте новый тег». Метки нет у образов до 0.12.0 (например, `0.11.0-ga`): они заведомо собраны из других исходников, поэтому выпущенный тег не подхватится вместо новой сборки;
- образа на узле нет, а тег есть в реестре — берёт образ из реестра (`docker pull`), а не собирает заново: иначе тег в реестре перезаписался бы другим образом;
- `ERA_REBUILD=1` с тегом, который уже есть в реестре, — ошибка: выпущенный тег не перезаписывается.

В `log4j2.xml` и `e2e/` отпечаток не входит: файл журналов подключается к контейнеру как docker config, а e2e в образ не попадает. Поэтому 0.12.0-rc2 (новые логгеры синхронизации в `log4j2.xml`, сценарий «не входил после обновления» в e2e) работает на том же образе `era-analyst:0.12.0-rc1` (метка `dd8d2bdf7297efd7`), а снимок исходников публикуется как `v0.12.0-rc2`: в нём актуальный `log4j2.xml`.

## Версия ERA Analyst (0.13.0)

До 0.13.0 версия выпуска зашивалась в образ: `ARG ERA_ANALYST_VERSION` в `Dockerfile` (метка `org.opencontainers.image.version`) и тег по умолчанию в `build.sh`. Оба файла входят в отпечаток исходников, поэтому при выпуске GA из принятого rc их нельзя было поправить без нового образа, и в образе `0.12.0-ga` метка осталась `0.12.0-rc1`. В интерфейсе версии ERA не было вовсе: окно «О ERA Analyst» и `/api/session/properties` показывали только версию Metabase.

С 0.13.0 версию задаёт стенд при запуске, а не образ:

- версия стенда — файл `VERSION` в корне репозитория (`0.13.0`). `era-stack.sh` читает его в `ERA_VERSION` (значение из окружения главнее), проверяет вид `X.Y.Z` или `X.Y.Z-rcN`, а `stack.yaml` передаёт его сервису `analyst` как `MB_ERA_VERSION`;
- настройка `era-version` (`overlay/src/metabase/era_guardian/settings.clj`, публичная, только из окружения) отдаёт её в `/api/session/properties`;
- окно «Справка» → «О ERA Analyst» (патч `0016-era-version-from-env.patch`) показывает «У вас версия 0.13.0», строкой ниже — «На основе Metabase v0.64.13» и дату сборки. Без `MB_ERA_VERSION` окно показывает версию Metabase, как раньше;
- диагностика «Администрирование» → «Инструменты» → «Справка» (`/api/bug-reporting/details`) получила поле `metabase-info.era-analyst-version`;
- `version.tag`, `version.properties` в `metabase.jar` и `metabase-info.version` остаются версией Metabase (`v0.64.13`): на них опираются проверка обновлений и код Metabase, менять их нельзя;
- в `Dockerfile` нет ни `ARG ERA_ANALYST_VERSION`, ни метки версии; тег по умолчанию в `build.sh` берётся из `VERSION`. Файл `VERSION` в отпечаток не входит (на содержимое образа он не влияет), поэтому смена `0.13.0-rc1` → `0.13.0` отпечаток не меняет.

Выпуск GA из принятого rc: в `VERSION` — версия выпуска, в `era.env` — `ERA_ANALYST_IMAGE_TAG` с ней же, затем `./era-stack.sh build` (перетегирование без сборки) и `up`. Образ тот же, а интерфейс и API показывают новую версию. Так выпущен 0.13.0: `era-analyst:0.13.0` — образ `0.13.0-rc1` (отпечаток `17c25c3837828042`). e2e сверяет `era-version` с `VERSION` (или `ERA_E2E_VERSION`).

## Публикация исходного кода

Открытый репозиторий https://github.com/rychernov/era-analyst — снимки этого каталога без истории внутреннего репозитория: один коммит на выпуск и аннотированный тег с тем же именем, что тег выпуска стенда. При каждом выпуске стенда, где менялся Analyst (патчи, overlay, i18n, branding, сборка, `log4j2.xml`), после проверки выпуска и до публикации релиза:

```bash
stand/analyst/publish-public.sh v0.12.0            # снимок stand/analyst из тега v0.12.0
stand/analyst/publish-public.sh v0.12.0 <коммит>   # тег стенда ещё не поставлен: снимок из коммита выпуска
```

Скрипт берёт `stand/analyst` из указанного коммита (`git archive`, без незакоммиченных изменений), кладёт `public/README.md` как `README.md`, этот файл — как `STAND.md`, `public/LICENSE` — как `LICENSE`, проверяет снимок (gitleaks, если установлен, адреса и имена серверов, ссылки на внутренний репозиторий, UTF-8 без BOM), делает коммит и аннотированный тег и отправляет их. Если тег в `era-analyst` уже есть, скрипт останавливается: теги не перезаписываются. В `era.env` выпуска `ERA_ANALYST_SOURCE_URL` указывает на `https://github.com/rychernov/era-analyst/tree/<тег>`. Если Analyst в выпуске не менялся, публиковать не нужно, а ссылка остаётся на тег последней публикации.

## Вход через ERA Guardian

Своя реализация OIDC Authorization Code + PKCE (S256), клиент `era-analyst` (конфиденциальный) в realm Guardian (`keycloak/realm.json`, применяет `guardian-config`). Маршруты:

| Маршрут | Назначение |
|---|---|
| `GET /auth/sso/era-guardian` | начало входа: state, nonce и `code_verifier` в зашифрованной cookie (AES-GCM, ключ `era_analyst_state_key`, 10 минут), редирект на `authorization_endpoint` |
| `GET /auth/sso/era-guardian/callback` | проверка state, обмен кода на токены (с `code_verifier` и секретом клиента), проверка ID-токена, создание или обновление пользователя, синхронизация групп, штатный сеанс Metabase |
| `GET /auth/sso/era-guardian/logout` | завершение сеанса Metabase и RP-initiated logout: `end_session_endpoint` с `id_token_hint` и `post_logout_redirect_uri` |
| `POST /auth/sso/era-guardian/back-channel-logout` | OIDC Back-Channel Logout: Guardian сообщает о выходе в другом приложении, сеансы пользователя в Analyst удаляются |

Проверка ID-токена: подпись по JWKS Guardian (`kid`, алгоритмы `MB_ERA_OIDC_ALGORITHMS`, `none` и HMAC не принимаются; неизвестный `kid` — одно обновление JWKS не чаще раза в 30 секунд), `iss` = `MB_ERA_OIDC_ISSUER`, `aud` содержит client_id (при нескольких аудиториях — `azp` = client_id), `exp`, `iat` (обязателен, не в будущем) и `nbf` с допуском `MB_ERA_OIDC_CLOCK_SKEW_SECONDS` (60 с), `nonce` из cookie, `email` обязателен. Logout-токен back-channel проверяется так же (подпись, `iss`, `aud`, событие `backchannel-logout`, нет `nonce`). Ошибка любой проверки — отказ во входе и запись в журнал без токена.

Пользователь: при первом входе создаётся по `email` (имя и фамилия — `given_name`, `family_name`), при следующих имя и фамилия обновляются из токена; `sso_source` = `era-guardian`. Сеанс — штатный механизм Metabase (cookie `metabase.SESSION`). Отказы показываются на странице входа по-русски (`?era_error=…`): нет групп Analyst (`no_access`), неверный или устаревший state (`invalid_state`; ответ Guardian с ошибкой без верного state — тоже он), Guardian вернул ошибку при верном state (`idp_error`), токен не прошёл проверку (`invalid_token`), в учётке нет email (`email_missing`), вход не настроен или Guardian недоступен (`config`).

Выход: «Выйти» в Analyst завершает сеанс Metabase и сеанс Guardian (RP-initiated logout), остальные приложения ERA теряют сеанс так же, как при общем выходе из них (раздел «Общий выход» `stand/README.md`; проверено на Conductor), затем браузер возвращается на страницу входа Analyst «Вы вышли из ERA Analyst». Выход в Conductor или Integrator завершает сеанс Analyst через back-channel. `ERA_SSO_LOGOUT=false` (общий параметр стенда) — выход только из Analyst.

Автоматический вход: при включённом OIDC и выключенном парольном входе страница входа сразу ведёт в Guardian, кроме страницы после выхода и страницы ошибки (иначе пользователя снова впускало бы).

### Параметры

Все настройки — переменные окружения (в `stack.yaml` из `era.env` и `secrets/`), секреты — файлами `*_FILE`. Через интерфейс администратора они не меняются.

| Переменная | На стенде | Назначение |
|---|---|---|
| `MB_ERA_OIDC_ENABLED` | `true` | вход через Guardian |
| `MB_ERA_OIDC_ISSUER` | `https://guardian.<домен>/realms/<realm>` | ожидаемый `iss`, адрес для браузера |
| `MB_ERA_OIDC_DISCOVERY_URL` | `http://keycloak:8180/realms/<realm>/.well-known/openid-configuration` | discovery внутри сети стенда (по умолчанию — от issuer) |
| `MB_ERA_OIDC_CLIENT_ID` | `ERA_ANALYST_OIDC_CLIENT_ID` (`era-analyst`) | клиент в Guardian |
| `MB_ERA_OIDC_CLIENT_SECRET_FILE` | `era_analyst_oidc_client_secret` | секрет клиента |
| `MB_ERA_OIDC_SCOPES` | `openid profile email` | |
| `MB_ERA_OIDC_GROUPS_CLAIM` | `groups` | claim с группами (строка, строка через запятую или массив; ведущий `/` пути группы отбрасывается) |
| `MB_ERA_OIDC_GROUP_MAPPINGS` | JSON из `ERA_ANALYST_*_GROUP` | маппинг групп, ниже |
| `MB_ERA_OIDC_STATE_KEY_FILE` | `era_analyst_state_key` | ключ cookie состояния входа |
| `MB_ERA_OIDC_AUTO_REDIRECT` | `true` (по умолчанию) | сразу вести на Guardian |
| `MB_ERA_SSO_LOGOUT` | `ERA_SSO_LOGOUT` | RP-initiated logout в Guardian при выходе |
| `MB_ERA_OIDC_LOGOUT_REDIRECT` | — | куда вернуть после выхода (по умолчанию `/auth/login?logged_out=1`) |
| `MB_ERA_OIDC_ALGORITHMS` | `RS256,PS256,ES256` | допустимые алгоритмы подписи |
| `MB_ERA_OIDC_CLOCK_SKEW_SECONDS` | `60` | допуск часов |
| `MB_ERA_OIDC_HTTP_TIMEOUT_MS` | `10000` | тайм-аут запросов к Guardian |
| `MB_ERA_PASSWORD_LOGIN_ENABLED` | `ERA_ANALYST_PASSWORD_LOGIN` (`false`) | аварийный парольный вход, ниже |
| `MB_ERA_LOCAL_ADMIN_EMAIL` | `ERA_ANALYST_LOCAL_ADMIN_EMAIL` | единственная учётка, которой разрешён парольный вход |
| `MB_ERA_SOURCE_URL` | `ERA_ANALYST_SOURCE_URL` | ссылка «Исходный код» |
| `MB_ERA_HIDE_UPSELLS` | `ERA_ANALYST_HIDE_UPSELLS` (`true`) | скрыть рекламу платных функций Metabase, раздел «Реклама платных функций» ниже (по умолчанию в коде `false` — как в штатной OSS) |
| `MB_ERA_HTTP_LOG_LEVEL` | `ERA_ANALYST_HTTP_LOG_LEVEL` (`DEBUG`) | уровень журнала запросов `metabase.server.middleware.log` (`log4j2.xml`), раздел «Логи и проверки здоровья» |
| `MB_ERA_LOG_HEALTHCHECKS` | `ERA_ANALYST_LOG_HEALTHCHECKS` (`false`) | `true` — писать в журнал и успешные проверки здоровья `GET /api/health` (диагностика) |
| `MB_ERA_SYNC_LOG_LEVEL` | `ERA_ANALYST_SYNC_LOG_LEVEL` (`WARN`) | 0.12.0: уровень логгеров синхронизации метаданных и поиска (`log4j2.xml`), раздел «Логи и проверки здоровья» |

Остальные параметры Metabase — штатные `MB_*`: база приложения (`MB_DB_*`, пароль `era_analyst_db_password`), `MB_ENCRYPTION_SECRET_KEY` (`era_analyst_encryption_key`, после первого запуска не менять — иначе не расшифруются параметры подключений), `MB_SITE_URL`, `MB_SITE_NAME=ERA Analyst`, `MB_SITE_LOCALE=ru`; проверка обновлений и анонимная статистика выключены.

### Маппинг групп

`MB_ERA_OIDC_GROUP_MAPPINGS` — JSON-объект «группа Guardian → группа Metabase» (значение — строка или массив строк). Имена групп Guardian сравниваются без учёта регистра. Целевое имя `Administrators` — встроенная группа администраторов Metabase (её участники — суперпользователи), остальные группы создаются при первом входе пользователя, которому они положены. На стенде (по аналогии с Conductor, Integrator и Courier):

```json
{"RBPA_ANALYST_ADMIN": "Administrators",
 "RBPA_PLATFORM_ADMIN": "Administrators",
 "RBPA_ANALYST_VIEWERS": "ERA Analyst: просмотр"}
```

Имена берутся из `ERA_ANALYST_ADMIN_GROUP`, `ERA_PLATFORM_ADMIN_GROUP` и `ERA_ANALYST_VIEWER_GROUP` в `era.env`; в коде групп нет. При каждом входе членство пользователя во всех группах из маппинга приводится к его группам в Guardian (добавляется и удаляется, в том числе Administrators), группы вне маппинга не трогаются — их можно вести вручную. Пользователь без единой группы из маппинга в Analyst не входит: «Ваша учётная запись ERA Guardian не входит ни в одну группу ERA Analyst. Обратитесь к администратору за доступом.»

Права на стенде задаёт `analyst-init`: «ERA Analyst: просмотр» и «Все пользователи» видят коллекцию «ERA: демо» и не пишут своих запросов к источнику «ERA Conductor (Operaton)»; администраторы — всё.

### Аварийный парольный вход

По умолчанию вход по паролю выключен для всех: `POST /api/session` отвечает 401 «Вход по паролю отключён. Войдите через ERA Guardian.», на странице входа только кнопка Guardian. На случай, когда Guardian недоступен:

```bash
# era.env: ERA_ANALYST_PASSWORD_LOGIN=true
./era-stack.sh up
```

После этого на странице входа появляется «Войти с email», автоматический переход в Guardian выключается, и войти паролем может только локальный администратор `ERA_ANALYST_LOCAL_ADMIN_EMAIL` (на стенде `analyst-admin@corp.example.com`, пароль — `secrets/era_analyst_admin_password`). Остальным пользователям, в том числе созданным через Guardian, вход по паролю по-прежнему запрещён. После работ верните `false` и выполните `./era-stack.sh up`.

### Закрытые пути входа мимо Guardian

В Metabase OSS 64.13 проверены все маршруты, которые создают сеанс. Пользователь (кроме аварийного администратора) входит только через ERA Guardian.

| Путь | В OSS 64.13 | В ERA Analyst |
|---|---|---|
| `POST /api/session` (пароль, LDAP) | есть | закрыт патчем 0002: 401 «Вход по паролю отключён. Войдите через ERA Guardian.»; LDAP-вход идёт тем же маршрутом и тоже закрыт |
| `POST /api/session/google_auth` | есть | закрыт патчем 0010 для всех: 403 «Вход через Google отключён. Войдите через ERA Guardian.», даже если клиент Google был настроен раньше; раздел Google в «Аутентификации» неактивен с пояснением, пункт меню скрыт, провайдер Google не показывается на странице входа |
| `POST /api/session/reset_password` (ссылка сброса и ссылка-приглашение) | есть | закрыт патчем 0010: 403 «Сброс пароля по ссылке отключён. Войдите через ERA Guardian.» для всех, кроме аварийного администратора при `ERA_ANALYST_PASSWORD_LOGIN=true`; токен проверяется после этого запрета, поэтому ссылки «Сбросить пароль» и приглашения из админки для пользователей Guardian не дают войти |
| `POST /api/session/forgot_password` | есть | письмо уходит только аварийному администратору (патч 0002) |
| `/auth/sso/slack-connect` (режим «вход через Slack») | есть | закрыт патчем 0010: 403; режим «только привязка Slack» к уже открытому сеансу работает |
| JWT, SAML, OIDC Metabase (`/auth/sso`, `/api/ee/sso/*`) | только в enterprise | в OSS-маршрутах нет: `/auth/sso/*`, кроме `slack-connect` и `era-guardian`, отвечает «не включено»; в jar нет `metabase_enterprise` |
| magic-link | нет | в OSS нет маршрута; провайдер «секрет по email» используется только сбросом пароля |
| support access grant | только в enterprise | нет |
| MFA (`/api/session/mfa*`) | есть | работает только после парольного входа, то есть закрыт вместе с ним |
| `/api/setup` | есть | одноразовый, выполнен `analyst-init` при первом запуске |
| сервер OAuth (`/oauth/*`, для MCP) | есть | `authorize` ведёт на `/auth/login` и требует сеанса, то есть входа через Guardian; `client_credentials` нет |

Не являются входом пользователя и остаются штатными: API-ключи (создаёт администратор), публичные ссылки (включает администратор, «Публичный доступ»), статическое встраивание с JWT (выключено).

## Текущий пользователь в SQL (0.12.0)

В SQL-вопросах можно использовать две зарезервированные переменные:

| Переменная | Значение |
|---|---|
| `{{era_user_login}}` | логин текущего пользователя в ERA Guardian (`preferred_username` из ID-токена, например `iivanov`) — тот же, что `assignee` задач Operaton |
| `{{era_user_email}}` | email текущего пользователя ERA Analyst |

Пример — демо-вопрос «Мои задачи в ERA Conductor» на дашборде «Процессы ERA Conductor» (`init.py`):

```sql
SELECT t.name_ AS "Задача", coalesce(d.name_, d.key_) AS "Процесс",
       e.business_key_ AS "Бизнес-ключ", t.create_time_ AS "Создана"
FROM act_ru_task t
JOIN act_re_procdef d ON d.id_ = t.proc_def_id_
LEFT JOIN act_ru_execution e ON e.id_ = t.proc_inst_id_
WHERE t.assignee_ = {{era_user_login}}
ORDER BY t.create_time_ DESC
```

Как это работает:

- Логин сохраняется при каждом входе через ERA Guardian в атрибуты пользователя Metabase (`login_attributes`, ключ `era_login`); пустой `preferred_username` сохранённый логин не стирает. Email — штатное поле пользователя (из ID-токена).
- Значения подставляет сервер в начале `substitute-parameters` (`metabase.query-processor.middleware.parameters`, патч 0014): находит переменные в SQL всех этапов запроса и задаёт им тип «Текст», обязательность и значение текущего пользователя. Дальше работает штатная подстановка Metabase, поэтому значения уходят в БД параметрами подготовленного запроса (`?`), а не текстом SQL. Только эти две переменные, без `set_config` и политик RLS в PostgreSQL.
- Значения от клиента не принимаются: параметр запроса, нацеленный на `era_user_login` или `era_user_email` (по имени или по id переменной), — отказ «Переменные era_user_login и era_user_email заполняет ERA Analyst для текущего пользователя; передавать их значения в запросе нельзя». Значение по умолчанию в описании переменной (например, `default` в ad-hoc запросе через `/api/dataset`) заменяется значением текущего пользователя. Для сохранённого вопроса (`/api/card/:id/query`, дашборд) такие параметры Metabase отбрасывает ещё раньше: у вопроса нет параметров для этих переменных, и значения остаются своими.
- Виджетов фильтров для этих переменных нет: они не попадают в параметры вопроса (`template-tag-parameters`, патч 0014) и скрыты во фронтенде — в боковой панели переменных редактора SQL, в параметрах вопроса и в сопоставлении фильтров дашборда (патч 0015). В редакторе SQL переменная пишется как обычно, `{{era_user_login}}`.
- Кеш: подставленные значения — часть запроса, а ключ кеша Metabase (`query-hash`) считается по запросу после подстановки параметров. У разных пользователей ключи разные, и результат из кеша одного пользователя другому не возвращается (unit-тест и e2e при включённом кеше).
- Пользователь, который ещё не входил после обновления на 0.12.0 (логин не сохранён): вопрос с `{{era_user_login}}` не выполняется с ошибкой «Логин текущего пользователя в ERA Guardian пока неизвестен: выйдите и один раз войдите в ERA Analyst через ERA Guardian, затем выполните вопрос снова». Чужое или пустое значение не подставляется. Вопросы только с `{{era_user_email}}` работают сразу.
- Публичные ссылки и встраивание (`public-*`, `embedded-*`): отказ «Этот вопрос использует текущего пользователя (переменные era_user_login или era_user_email) и не работает по публичной ссылке или во встраивании. Откройте его в ERA Analyst после входа через ERA Guardian». Сообщение показывается и на публичной странице: тип ошибки `unsupported-feature` Metabase не заменяет общим «Произошла ошибка». Запуск без пользователя вообще — отказ «…выполняется только для пользователя, вошедшего в ERA Analyst».
- Подписки на дашборды и уведомления (alerts) Metabase выполняет от имени их создателя (`notification.execute`, `with-current-user creator_id`). Поэтому в письме или сообщении все получатели видят данные создателя подписки — его логин и email, а не свои. Для персональных рассылок каждый пользователь создаёт подписку сам.
- Вопросы без этих переменных выполняются как раньше.

## Реклама платных функций

`ERA_ANALYST_HIDE_UPSELLS` в `era.env` (`MB_ERA_HIDE_UPSELLS` в контейнере, на стенде `true`) скрывает рекламу Metabase Pro, Enterprise и Cloud. При `false` интерфейс такой же, как в штатной Metabase OSS 64.13 (проверено). После смены значения — `./era-stack.sh up`.

Что скрыто при `true` (патч 0012, флаг читает `isEraUpsellsHidden()` во фронтенде):

- Значки-«самоцветы» платных функций, баннеры и карточки «Перейти на Pro» (`UpsellWrapper`, `UpsellWrapperDismissible`, `UpsellGem`, `UpsellCard` возвращают `null`), кнопка «Магазин» (`StoreLink`) в шапке админки, баннер платного плана и строка про шрифты в «Внешнем виде» встраивания.
- Пункты меню и страницы, которые целиком реклама: «Лицензия», «Cloud», «Внешний вид» (white label), «Удалённая синхронизация», «Пользовательские визуализации» в настройках; «Арендаторы» в «Людях»; «Темы» встраивания; вкладка «Встроенный» в «ИИ»; вкладка «Инсайты» у дашбордов и вопросов; в Data Studio — «Семантический слой» (библиотека), группа «Инструменты» (схема, граф зависимостей) и «Удалённая синхронизация»; в Monitor — «Диагностика зависимостей» и «Вопросы с ошибками». Пустые группы меню и разделители не остаются.
- Прямой адрес скрытой страницы ведёт на штатную страницу «Мы немного заблудились…» внутри раздела (меню остаётся) или в родительский раздел: `/monitor` открывает «Задачи», `/data-studio` — «Подключённые данные», `/admin/people/tenants` — «Люди».

Остаются: ссылки на документацию, «Как пользоваться Metabase», «Получить помощь» в «Справке», «Powered by Metabase», лицензии и копирайты.

## Цвета шапки админки

Штатный фиолетовый шапки админки (`navbar-admin`, `-inverse`, `-secondary` и устаревшие `admin-navbar*`) заменён цветами брендбука ERA (`overlay/frontend/src/metabase/era/theme.ts`). Белый текст на шапке — WCAG AA (≥ 4.5:1):

| Тема | Шапка | Ховер и активный пункт | Вторичный (рамки, неактивное) |
|---|---|---|---|
| Светлая | Blue #2563EB, 5,17:1 | #1D4ED8, 6,70:1 | #93C5FD |
| Тёмная | #1D4ED8, 6,70:1 | #1E40AF, 8,72:1 | #3B82F6 |

Акцент тёмной темы rc1 (#3B82F6) под белым текстом даёт только 3,68:1, поэтому на шапке используется более тёмный #1D4ED8. Те же токены используют дерево фильтров, таблица прав, уведомление об устаревании и кнопка «Магазин» — фиолетового там тоже нет. В «Людях» аватары администраторов (раньше фиолетовый `accent2`) — цвет шапки, подпись группы «Администрирование» (раньше `core-filter`) — цвет бренда (патч 0013). Цвет `filter` конструктора запросов и палитра графиков не менялись.

## Внешний вид

- Тема ERA в OSS-фронтенде: фирменный цвет Analyst — Blue #2563EB (направление Intelligence & Observability), шрифт Inter для всего интерфейса, светлая и тёмная тема (переключатель на странице входа и «Тема» в настройках учётной записи). Палитра графиков Metabase не менялась.
- Имя «ERA Analyst» — во вкладке браузера, навбаре, favicon, на странице входа, в текстах загрузки и в окне «О ERA Analyst» (`MB_SITE_NAME` и «имя приложения»).
- Страница входа построена как страница Guardian 0.8.0: слева логотип, подзаголовок, «Powered by Metabase», заголовок «Войти в ERA Analyst», сообщение и кнопка «Войти через ERA Guardian», внизу — уведомление об AGPL-3.0 и ссылка на исходный код; справа иллюстрация для светлой и тёмной темы. На узком экране (390 px) иллюстрация скрывается.
- Логотипа Analyst в брендбуке 2.0.2 не было: логотип (слово «ERA» + «Analyst» фирменным синим, Inter Bold), знак «E» на синем квадрате для favicon и навбара и иллюстрация с графиками построены по образцу логотипов Guardian и Observer генераторами `branding/make-logo.py` и `branding/make-art.py`.
- Новые строки ERA — через штатный i18n Metabase: в коде английские (`t\`…\``), русские — `i18n/era-analyst.ru.po`; `apply.sh` дописывает их в `locales/ru.po` со ссылками на исходные файлы, чтобы сборка разложила их во фронтенд и бэкенд. Онбординг Metabase («Как пользоваться Metabase» и т. п.) и Metabot оставлены как есть.

## Логи и проверки здоровья

Healthcheck сервиса `analyst` (`curl http://127.0.0.1:3000/api/health` каждые 15 с, `stack.yaml`) раньше давал 240 строк в час вида `DEBUG middleware.log :: GET /api/health 200 1ms …` в `docker service logs`, на странице «Мониторинг» → «Журналы приложения» и в ERA Observer. С 0.11.0-rc3 Metabase запускается со своим `log4j2.xml`:

- Файл — штатный `resources/log4j2.xml` тега v0.64.13 (консоль, формат строк, маскирование `:basic-auth`, `EVAL_TRACE_ROUTING`, уровни логгеров) и один новый логгер `metabase.server.middleware.log`. Образ не пересобирается: файл подключён как docker config `analyst_log4j2-<хеш>` в `/etc/era/analyst/log4j2.xml`, путь — `-Dlog4j.configurationFile=file:/etc/era/analyst/log4j2.xml` в конце `JAVA_OPTS` (память и кодировка остаются, `run_metabase.sh` дописывает свои опции после). Новый хеш — новое имя config, поэтому правка файла применяется обычным `./era-stack.sh up`.
- «Журналы приложения» читают appender в памяти, который Metabase добавляет ко всем логгерам из файла сам (`metabase.logger.core`) и передаёт ему фильтр логгера. Настраивать для страницы ничего не нужно, а фильтр действует одинаково на страницу и на вывод контейнера.
- На логгере — `RegexFilter` (`onMatch=DENY`, `onMismatch=NEUTRAL`): отбрасывается сообщение `GET /api/health 2xx`, перед словами допускаются ANSI-коды цвета `ESC[…m` (при `MB_COLORIZE_LOGS=true` Metabase окрашивает строку целиком: `ESC[32mGET /api/health 200 …ESC[0m`). `/api/health` с кодом 503 (Metabase ещё запускается, уровень ERROR), 4xx и любые другие запросы остаются.
- `ERA_ANALYST_HTTP_LOG_LEVEL` (`MB_ERA_HTTP_LOG_LEVEL`, в файле `${env:MB_ERA_HTTP_LOG_LEVEL:-DEBUG}`) — уровень журнала запросов. `DEBUG` — как в штатной Metabase: успешные запросы и ответы 400–402 на DEBUG, 403–499 на WARN, 5xx на ERROR. `INFO` убирает строки DEBUG (успешные запросы и 400–402), остаются 403–499 и 5xx. Остальные логгеры не меняются.
- `ERA_ANALYST_LOG_HEALTHCHECKS=true` (`MB_ERA_LOG_HEALTHCHECKS`) — фильтр не создаётся (штатный арбитр log4j2 `EnvironmentArbiter` внутри `<Select>`), успешные проверки снова пишутся на DEBUG. Значение сравнивается точно: только `true` в нижнем регистре.
- `ERA_ANALYST_SYNC_LOG_LEVEL` (0.12.0, `MB_ERA_SYNC_LOG_LEVEL`, в файле `${env:MB_ERA_SYNC_LOG_LEVEL:-WARN}`) — уровень логгеров `metabase.sync` (`sync.util`, `sync.analyze`, `sync.sync-metadata.*`, `sync.field-values`), `metabase.analyze` (`analyze.fingerprint`), `metabase.search.core` и `metabase.search.appdb.index`. `WARN` (по умолчанию) — без плановых INFO-строк ежечасной синхронизации и анализа БД и переиндексации поиска: «STARTING/FINISHED step…», «Fingerprinting N fields…», прогресс «Analyzed […]», около 80 строк в час на демо-стенде и около 180 в первый час после установки. WARN и ERROR этих логгеров остаются. `INFO` — как в штатной Metabase, `DEBUG` — диагностика. Сама синхронизация не меняется.

Значения меняются в `era.env` и применяются `./era-stack.sh up` (Analyst перезапускается).

В ERA Observer проверки Analyst отсекает ещё и Fluent Bit (`observer/fluent-bit/healthchecks.lua`, флаг `ERA_LOG_DROP_HEALTHCHECKS`, `stand/README.md`, раздел «Доставка журналов»). Поэтому при `ERA_ANALYST_LOG_HEALTHCHECKS=true` строки проверок появляются в `docker service logs` и на странице «Журналы приложения», а в OpenSearch — только если ещё и `ERA_LOG_DROP_HEALTHCHECKS=false`.

## Перенос на Metabase 64.14 и новее

Изменения ERA — патчи поверх тега, поэтому перенос на следующий выпуск LTS-ветки 64.x механический:

1. Узнать SHA коммита нового тега: `git ls-remote https://github.com/metabase/metabase refs/tags/v0.64.14`.
2. Собрать с новым тегом в отдельном каталоге исходников:
   ```bash
   ERA_ANALYST_SRC=~/.cache/era-analyst/metabase-64.14 ERA_ANALYST_MB_TAG=v0.64.14 \
   EXPECTED_SHA=<sha> ./analyst/build.sh era-analyst:<версия>
   ```
3. Если `git apply --check` остановился на патче: в клоне на новом теге вручную внести изменение из этого патча, проверить сборку и переснять патч (`git diff -- <файлы патча> > patches/000N-….patch`). Патчи маленькие и затрагивают по одному-два файла, `enterprise/` не затрагивают.
4. Обновить `EXPECTED_SHA` и тег по умолчанию в `patches/apply.sh` и `build.sh`, версию в `Dockerfile`, тег образа в `stack.yaml` и `era-stack.sh`.
5. Unit-тесты запускаются в `build.sh`. Если в новом выпуске изменились внутренние API (`metabase.auth-identity`, `metabase.sso.core`, `metabase.permissions.core`, `metabase.session`), тесты или компиляция `metabase.era-guardian` это покажут.
6. Сравнить `resources/log4j2.xml` нового тега с `log4j2.xml` (вне блока ERA) и перенести изменения.
7. Проверить на стенде `e2e/e2e.py` и строки: новые строки ERA в `ru.json` (страница входа по-русски).

На новую мажорную версию (65 и выше) перенос тоже возможен, но объём правок патчей заранее неизвестен.

## Проверка

- Unit-тесты (Clojure, `clojure -X:dev:test`, запускает `build.sh`): текущий пользователь в SQL (0.12.0: свои значения у двух пользователей, параметры подготовленного запроса, разные ключи кеша, замена значения по умолчанию, отказ значениям от клиента по имени и id, без пользователя, публичные ссылки и встраивание, логин не сохранён, только email, вопросы без переменных, сохранение логина, переменные не становятся параметрами вопроса), PKCE, зашифрованная cookie состояния, проверка state и безопасного адреса возврата, разбор настроек, маппинг групп и синхронизация членства, допуск пользователя, парольный вход только для локального администратора, ID-токен (подпись, чужой ключ, `alg: none`, HMAC, неверные `iss`, `aud`, `azp`, просроченный, `nbf` в будущем, неверный и отсутствующий `nonce`, без `email`), выбор ключа JWKS, logout-токен, запрет входа через Google, флаг рекламы, запрет сброса пароля по ссылке — 25 тестов, 130 проверок, 0 ошибок.
- Сквозная проверка на стенде: `python3 e2e/e2e.py --domain localhost` — 24 проверки: вход IIvanov и PPetrov, права, отказ OOther, выход из Analyst и из Conductor, тема на странице входа, выключенный парольный вход; с 0.12.0 — свои логин и email у IIvanov и PPetrov, «Мои задачи», подмена значений через API, кеш у двух пользователей, с 0.12.0-rc2 — «не входил после обновления»: e2e убирает `era_login` из `login_attributes` PPetrov через API администратора (`PUT /api/user/:id`), вопрос отвечает «Логин текущего пользователя в ERA Guardian пока неизвестен…», после повторного входа — свои логин и email; отказ публичной ссылки (кеш и публичный доступ на время проверки включаются и возвращаются как были).
- Обход интерфейса (0.11.0-rc2): около 80 страниц под IIvanov и PPetrov — админка, Data Studio, Monitor, дашборд, вопрос, «Подробнее», «Новый», профиль — без значков, баннеров и ссылок на metabase.com/upgrade, store.metabase.com, pricing и cloud; скрытые адреса — 404 внутри раздела или родительский раздел, без белого экрана; фиолетового цвета на страницах админки нет. Снимки «до» и «после» — `docs/screenshots/0.11.0/upsells-before/` и `docs/screenshots/0.11.0/`.
- Журналы (0.11.0-rc3): после обновления и на чистой установке в `docker service logs` и «Журналах приложения» нет `GET /api/health 200`, запросы IIvanov (`GET /api/user/current`, `POST /api/dataset`) пишутся на DEBUG; переключатели `ERA_ANALYST_HTTP_LOG_LEVEL=INFO` и `ERA_ANALYST_LOG_HEALTHCHECKS=true` проверены (`stand/README.md`, «0.11.0-rc3»).
