# ERA Analyst

ERA Analyst — форк [Metabase OSS](https://github.com/metabase/metabase) v0.64.13 (LTS) со входом через ERA Guardian (Keycloak, OpenID Connect) и внешним видом ERA. Здесь лежат исходные тексты изменений ERA: набор патчей к upstream, новые файлы и сценарии сборки. Из них и тега upstream воспроизводится полное дерево исходников, из которого собирается образ.

Репозиторий — исходный код изменённой версии, которую пользователи ERA Analyst получают по сети (GNU AGPL-3.0, раздел 13). Каждый выпуск — отдельный коммит-снимок и тег с тем же именем, что выпуск стенда ERA, в котором работает Analyst: `v0.11.0` — первый выпуск, `v0.12.0-rc1` — предварительный выпуск с переменными текущего пользователя в SQL, `v0.12.0-rc2` — тот же образ `era-analyst:0.12.0-rc1`, новые логгеры синхронизации в `log4j2.xml` и сценарий e2e «не входил после обновления», `v0.12.0` — выпуск 0.12.0 (образ `era-analyst:0.12.0-ga`, тот же, что в rc1 и rc2). `v0.13.0-rc1` — предварительный выпуск 0.13.0: версия ERA Analyst в интерфейсе задаётся окружением (`MB_ERA_VERSION`), окно «О ERA Analyst» показывает её и версию Metabase (образ `era-analyst:0.13.0-rc1`), `v0.13.0` — выпуск 0.13.0 (образ `era-analyst:0.13.0`, тот же, что в rc1). Сам стенд ERA (Operaton, ERA Guardian, ERA Observer и остальные сервисы) — отдельный проект, в этот репозиторий не входит.

## Основа

| | |
|---|---|
| Upstream | https://github.com/metabase/metabase |
| Тег upstream | `v0.64.13` |
| Коммит тега | `caf92aee2ba979b60103bf496c32a26ef75331ad` (`caf92ae`) |
| Редакция | OSS (`MB_EDITION=oss`) |

`patches/apply.sh` проверяет, что дерево стоит именно на этом коммите, и только после этого накладывает изменения.

## Сборка образа

Нужны Linux с Docker и доступ в интернет (клон Metabase, зависимости Maven, npm и bun). Сборка идёт в контейнере, на хосте ничего, кроме Docker, не требуется.

```bash
./build.sh era-analyst:0.12.0-ga        # образ выпуска 0.12.0
./build.sh my-registry/era-analyst:tag  # свой тег образа
ERA_ANALYST_SKIP_TESTS=1 ./build.sh     # без unit-тестов
```

Что делает `build.sh`:

1. Клонирует тег `v0.64.13` в `~/.cache/era-analyst/metabase` (каталог — `ERA_ANALYST_SRC`). При каждой сборке дерево возвращается к чистому тегу, `node_modules` и кэши сохраняются.
2. Собирает сборочный образ `era-analyst-builder:0.64` (`builder/Dockerfile`: Debian 12, Node.js 22, Temurin 25 JDK, Clojure CLI, bun), если его нет.
3. Запускает `patches/apply.sh`: проверяет SHA тега, копирует `overlay/`, применяет патчи `patches/0001…0015` по порядку (при конфликте сборка останавливается) и добавляет русские строки из `i18n/`.
4. Запускает unit-тесты `metabase.era-guardian.*` (25 тестов, 130 проверок).
5. Собирает `metabase.jar` штатным сценарием Metabase в редакции OSS и проверяет, что в jar нет ни одного файла `metabase_enterprise/`. Если такой файл есть, сборка останавливается с ошибкой.
6. Собирает образ выполнения по `Dockerfile`. Он повторяет `bin/docker/Dockerfile` Metabase: Temurin 25 JRE на Alpine, шрифты Noto с кириллицей для выгрузок PDF и PNG.

Ресурсы: сборочный контейнер ограничен 6 ГБ памяти (`ERA_ANALYST_BUILD_MEM`, по умолчанию `6g`) и 6 CPU (`ERA_ANALYST_BUILD_CPUS`, по умолчанию `6`). На диске нужно около 15 ГБ: исходники, `node_modules`, кэши. Кэши Maven, gitlibs и bun хранятся в томах Docker `era-analyst-m2`, `era-analyst-gitlibs` и `era-analyst-bun`. На машине с 8 vCPU и 16 ГБ памяти первая сборка занимает около 14 минут, повторная с кэшами — около 6 минут.

Наложить изменения на свой клон без сборки образа:

```bash
git clone --depth 1 --branch v0.64.13 https://github.com/metabase/metabase.git metabase
patches/apply.sh metabase
```

## Патчи

| Патч | Что меняет |
|---|---|
| `0001-backend-era-guardian-routes` | маршруты `/auth/sso/era-guardian`: начало входа, callback, выход, back-channel logout |
| `0002-backend-password-login-gate` | выключатель парольного входа: по умолчанию вход только через Guardian, аварийный вход — только для локального администратора |
| `0003-backend-application-name` | имя приложения «ERA Analyst» |
| `0004-frontend-era-module-and-logout` | модуль ERA во фронтенде, выход через Guardian |
| `0005-frontend-brand-color` | фирменный цвет ERA Blue `#2563EB` |
| `0006-frontend-login-page` | страница входа в стиле ERA Guardian |
| `0007-frontend-navbar-logo` | логотип ERA Analyst в навигации |
| `0008-frontend-powered-by` | «Powered by Metabase» в меню настроек администратора |
| `0009-frontend-color-scheme-anonymous` | светлая и тёмная тема на странице входа до входа пользователя |
| `0010-backend-close-bypass-logins` | закрыты пути входа мимо Guardian: Google, сброс пароля по ссылке, Slack Connect SSO |
| `0011-frontend-google-auth-disabled` | раздел Google в «Аутентификации» показан как выключенный |
| `0012-frontend-hide-upsells` | реклама платных функций скрыта флагом `MB_ERA_HIDE_UPSELLS` (`false` — как в штатной OSS) |
| `0013-frontend-admin-colors` | цвета администраторов в разделе «Люди» (`#2563EB`, `#1D4ED8`) |

Новые файлы лежат в `overlay/`:

- `overlay/src/metabase/era_guardian/` — вход через ERA Guardian на Clojure: настройки из окружения, Authorization Code + PKCE, state и nonce, проверка ID-токена и logout-токена по JWKS, маппинг групп, провайдер `auth-identity`;
- `overlay/test/` — unit-тесты;
- `overlay/frontend/src/metabase/era/` — тема ERA (цвет, шрифт Inter), логотип, страница входа;
- `overlay/resources/` — favicon, логотип, шрифт Inter.

Остальное:

- `i18n/` — русские строки ERA;
- `branding/` — исходники логотипа и иллюстраций;
- `log4j2.xml` — конфигурация журналов: штатная для v0.64.13 плюс фильтр успешных проверок здоровья.

Настройки задаются переменными окружения `MB_ERA_*` (вход через Guardian, маппинг групп, аварийный парольный вход, ссылка на исходный код `MB_ERA_SOURCE_URL`). Их описание и подробности интеграции со стендом ERA — в [`STAND.md`](STAND.md). Это документация каталога из исходного проекта стенда, поэтому в ней встречаются пути стенда (`stack.yaml`, `era.env`, `secrets/`) и его демо-значения: домены `*.localhost`, пользователи `IIvanov` и `PPetrov`, группы `RBPA_*`. `db-init.sh`, `init.py` и `e2e/` — задачи и сквозная проверка стенда.

## Лицензия и атрибуция

- Metabase — © Metabase, Inc. Код Metabase OSS распространяется по лицензии GNU AGPL-3.0. Изменения ERA в этом репозитории — производное произведение, они тоже распространяются по GNU AGPL-3.0: полный текст в [`LICENSE`](LICENSE). Файлы `LICENSE.txt` и `LICENSE-AGPL.txt` из upstream с перечнем сторонних компонентов Metabase кладутся в образ в `/app/licenses/`.
- Metabase — товарный знак Metabase, Inc. ERA Analyst не является продуктом Metabase, Inc. и не одобрен ею. Надпись «Powered by Metabase», уведомления о лицензии и копирайты Metabase сохранены в интерфейсе: на странице входа, в меню настроек администратора и в окне «О ERA Analyst».
- Кода Metabase Enterprise (каталог `enterprise/` и лицензия Metabase Commercial License) здесь нет: из него не скопировано ни строчки. Сборка идёт в редакции OSS, а `build.sh` прерывается, если в jar попадает `metabase_enterprise/`. Вход через ERA Guardian написан заново поверх OSS-механизма `auth-identity`, тема ERA сделана во фронтенде OSS.
- Шрифт Inter — SIL Open Font License 1.1, текст лицензии лежит рядом со шрифтом (`overlay/resources/frontend_client/app/assets/fonts/Inter-OFL.txt`).
