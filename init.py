#!/usr/bin/env python3
"""ERA Analyst 0.12.0: первичная настройка Metabase через API (задача analyst-init, при каждом up).

Идемпотентно, объекты ищутся по имени:
  1. первый запуск: /api/setup - локальный аварийный администратор (вход паролем - только он и только
     при ERA_ANALYST_PASSWORD_LOGIN=true), затем API-ключ задачи в томе analyst-init-state;
  2. группа зрителей (её же создаёт вход через Guardian - по маппингу групп);
  3. источник «ERA Conductor (Operaton)» - БД operaton под ролью analyst_reader (только чтение);
  4. права: зрители и «Все пользователи» не пишут своих запросов к источнику, видят только
     коллекцию «ERA: демо»;
  5. демо-вопросы и дашборд «Процессы ERA Conductor» (создаются, если их нет; правки пользователей
     не перезаписываются);
  6. ANALYST_DEMO_PROCESSES=true и в истории Operaton нет ни одного экземпляра (чистый стенд) -
     несколько демо-экземпляров процессов через /engine-rest, чтобы дашборду было что показать;
  7. 0.12.0: вопросы «Текущий пользователь» и «Мои задачи в ERA Conductor» с переменными
     {{era_user_login}}/{{era_user_email}} (добавляются и на существующий дашборд); при
     ANALYST_DEMO_PROCESSES=true - по одной открытой задаче на iivanov и ppetrov, если у них нет задач.
Только стандартная библиотека Python (образ apache/nifi:2.11.0).
"""
import json
import os
import sys
import time
import urllib.error
import urllib.request

MB = os.environ.get("ANALYST_URL", "http://analyst:3000").rstrip("/")
STATE = os.environ.get("ANALYST_INIT_STATE", "/state")
KEY_FILE = os.path.join(STATE, "api-key")
ADMIN_EMAIL = os.environ["ANALYST_ADMIN_EMAIL"]
ADMIN_PASSWORD = os.environ["ANALYST_ADMIN_PASSWORD"]
VIEWERS = os.environ.get("ANALYST_VIEWERS_GROUP", "ERA Analyst: просмотр")
DB_NAME = os.environ.get("ANALYST_SOURCE_NAME", "ERA Conductor (Operaton)")
COLLECTION = os.environ.get("ANALYST_DEMO_COLLECTION", "ERA: демо")
DASHBOARD = os.environ.get("ANALYST_DEMO_DASHBOARD", "Процессы ERA Conductor")
SOURCE = {
    "host": os.environ.get("ANALYST_SOURCE_HOST", "postgres"),
    "port": int(os.environ.get("ANALYST_SOURCE_PORT", "5432")),
    "dbname": os.environ.get("ANALYST_SOURCE_DB", "operaton"),
    "user": os.environ.get("ANALYST_READER_USER", "analyst_reader"),
    "password": os.environ["ANALYST_READER_PASSWORD"],
    "ssl": False,
    "tunnel-enabled": False,
    "advanced-options": False,
}


OPERATON_REST = os.environ.get("OPERATON_REST", "http://operaton:8080/engine-rest").rstrip("/")
DEMO_PROCESSES = os.environ.get("ANALYST_DEMO_PROCESSES", "false").lower() == "true"


def log(msg):
    print(f"[analyst-init] {msg}", flush=True)


class Api:
    def __init__(self):
        self.headers = {"Content-Type": "application/json"}

    def call(self, method, path, body=None, ok=(200, 202, 204)):
        data = None if body is None else json.dumps(body).encode()
        req = urllib.request.Request(MB + path, data=data, method=method, headers=self.headers)
        try:
            with urllib.request.urlopen(req, timeout=120) as r:
                raw = r.read()
                code = r.status
        except urllib.error.HTTPError as e:
            raw, code = e.read(), e.code
        if code not in ok:
            raise RuntimeError(f"{method} {path}: HTTP {code} {raw[:400].decode(errors='replace')}")
        return json.loads(raw) if raw.strip() else None

    def get(self, path):
        return self.call("GET", path)

    def post(self, path, body):
        return self.call("POST", path, body)

    def put(self, path, body):
        return self.call("PUT", path, body)


def wait_ready(api):
    for _ in range(180):
        try:
            if api.get("/api/health").get("status") == "ok":
                return
        except Exception:
            pass
        time.sleep(5)
    sys.exit("[analyst-init] Metabase не ответил за 15 минут")


def authenticate(api):
    props = api.get("/api/session/properties")
    if not props.get("has-user-setup"):
        log(f"первый запуск: администратор {ADMIN_EMAIL}")
        res = api.post("/api/setup", {
            "token": props["setup-token"],
            "user": {"email": ADMIN_EMAIL, "first_name": "Аварийный", "last_name": "администратор",
                     "password": ADMIN_PASSWORD, "site_name": "ERA Analyst"},
            "prefs": {"site_name": "ERA Analyst", "site_locale": "ru", "allow_tracking": False},
        })
        api.headers["X-Metabase-Session"] = res["id"]
        return create_key(api)
    if os.path.isfile(KEY_FILE):
        api.headers["X-API-Key"] = open(KEY_FILE).read().strip()
        try:
            api.get("/api/user/current")
            return
        except RuntimeError:
            api.headers.pop("X-API-Key")
            log("API-ключ задачи недействителен - пробую вход аварийного администратора")
    try:
        res = api.post("/api/session", {"username": ADMIN_EMAIL, "password": ADMIN_PASSWORD})
    except RuntimeError as e:
        log(f"нет API-ключа задачи, и вход паролем не прошёл ({e}). Настройка пропущена: включите "
            "ERA_ANALYST_PASSWORD_LOGIN=true, выполните ./era-stack.sh up, затем верните false.")
        sys.exit(0)
    api.headers["X-Metabase-Session"] = res["id"]
    create_key(api)


def admin_group_id(api):
    return next(g["id"] for g in api.get("/api/permissions/group") if g.get("magic_group_type") == "admin")


def create_key(api):
    # имя ключа видно в истории изменений («отредактировано пользователем ...»); имена уникальны
    name = "ERA: настройка стенда"
    if any(k.get("name") == name for k in api.get("/api/api-key")):
        name = f"{name} ({time.strftime('%Y-%m-%d %H:%M')})"
    res = api.post("/api/api-key", {"name": name, "group_id": admin_group_id(api)})
    os.makedirs(STATE, exist_ok=True)
    with open(KEY_FILE, "w") as f:
        f.write(res["unmasked_key"])
    os.chmod(KEY_FILE, 0o600)
    api.headers.pop("X-Metabase-Session", None)
    api.headers["X-API-Key"] = res["unmasked_key"]
    log(f"API-ключ задачи «{name}» сохранён в томе analyst-init-state")


def ensure_group(api, name):
    for g in api.get("/api/permissions/group"):
        if g["name"] == name:
            return g["id"]
    log(f"группа «{name}»")
    return api.post("/api/permissions/group", {"name": name})["id"]


def ensure_database(api):
    dbs = api.get("/api/database")
    dbs = dbs.get("data", dbs) if isinstance(dbs, dict) else dbs
    for d in dbs:
        if d["name"] == DB_NAME:
            api.put(f"/api/database/{d['id']}", {"details": SOURCE})
            return d["id"]
    log(f"источник «{DB_NAME}» ({SOURCE['user']}@{SOURCE['host']}/{SOURCE['dbname']})")
    return api.post("/api/database", {"engine": "postgres", "name": DB_NAME, "details": SOURCE,
                                      "is_full_sync": True, "auto_run_queries": True})["id"]


def ensure_collection(api):
    for c in api.get("/api/collection"):
        if c.get("name") == COLLECTION and not c.get("archived") and not c.get("personal_owner_id"):
            return c["id"]
    log(f"коллекция «{COLLECTION}»")
    return api.post("/api/collection", {"name": COLLECTION, "parent_id": None,
                                        "description": "Демо ERA Analyst: процессы ERA Conductor"})["id"]


def set_permissions(api, all_users, viewers, db_id, coll_id):
    graph = api.get("/api/permissions/graph")
    no_queries = {"view-data": "unrestricted", "create-queries": "no", "download": {"schemas": "full"}}
    api.put("/api/permissions/graph", {
        "revision": graph["revision"],
        "groups": {str(all_users): {str(db_id): no_queries}, str(viewers): {str(db_id): no_queries}},
    })
    cgraph = api.get("/api/collection/graph")
    api.put("/api/collection/graph", {
        "revision": cgraph["revision"],
        "groups": {str(all_users): {"root": "none", str(coll_id): "none"},
                   str(viewers): {"root": "read", str(coll_id): "read"}},
    })


STATUS_SQL = """SELECT CASE p.state_
         WHEN 'ACTIVE' THEN 'Выполняется'
         WHEN 'SUSPENDED' THEN 'Приостановлен'
         WHEN 'COMPLETED' THEN 'Завершён'
         WHEN 'EXTERNALLY_TERMINATED' THEN 'Прерван извне'
         WHEN 'INTERNALLY_TERMINATED' THEN 'Прерван процессом'
         ELSE p.state_ END AS "Статус",
       count(*) AS "Процессов"
FROM act_hi_procinst p
GROUP BY 1
ORDER BY 2 DESC"""

BY_DEFINITION_SQL = """SELECT coalesce(d.name_, d.key_) AS "Процесс",
       count(*) FILTER (WHERE p.end_time_ IS NULL) AS "Выполняется",
       count(*) FILTER (WHERE p.end_time_ IS NOT NULL) AS "Завершено"
FROM act_hi_procinst p
JOIN act_re_procdef d ON d.id_ = p.proc_def_id_
GROUP BY 1
ORDER BY 1"""

TASKS_SQL = """SELECT count(*) AS "Открытых задач" FROM act_ru_task"""

# 0.12.0: переменные текущего пользователя {{era_user_login}} и {{era_user_email}} - значения
# подставляет ERA Analyst на сервере (README.md, «Текущий пользователь в SQL»)
CURRENT_USER_SQL = """SELECT CAST({{era_user_login}} AS text) AS "Логин",
       CAST({{era_user_email}} AS text) AS "Email"
LIMIT 1"""

MY_TASKS_SQL = """SELECT t.name_ AS "Задача",
       coalesce(d.name_, d.key_) AS "Процесс",
       e.business_key_ AS "Бизнес-ключ",
       t.create_time_ AS "Создана"
FROM act_ru_task t
JOIN act_re_procdef d ON d.id_ = t.proc_def_id_
LEFT JOIN act_ru_execution e ON e.id_ = t.proc_inst_id_
WHERE t.assignee_ = {{era_user_login}}
ORDER BY t.create_time_ DESC"""


def user_tag(name, display):
    return {"id": f"era-{name}", "name": name, "display-name": display, "type": "text"}


LOGIN_TAG = user_tag("era_user_login", "Логин текущего пользователя")
EMAIL_TAG = user_tag("era_user_email", "Email текущего пользователя")

# (название, SQL, вид, настройки, переменные SQL)
CARDS = [
    ("Процессы по статусам", STATUS_SQL, "pie",
     {"pie.dimension": "Статус", "pie.metric": "Процессов"}, {}),
    ("Процессы по определениям", BY_DEFINITION_SQL, "bar",
     {"graph.dimensions": ["Процесс"], "graph.metrics": ["Выполняется", "Завершено"],
      "stackable.stack_type": "stacked"}, {}),
    ("Открытые задачи Tasklist", TASKS_SQL, "scalar", {}, {}),
    ("Текущий пользователь", CURRENT_USER_SQL, "table", {},
     {"era_user_login": LOGIN_TAG, "era_user_email": EMAIL_TAG}),
    ("Мои задачи в ERA Conductor", MY_TASKS_SQL, "table", {}, {"era_user_login": LOGIN_TAG}),
]

# Раскладка дашборда: (строка, колонка, ширина, высота) для вопросов CARDS по порядку
LAYOUT = [(0, 0, 12, 7), (3, 12, 12, 7), (0, 12, 12, 3), (7, 0, 12, 3), (10, 0, 24, 6)]


def ensure_cards(api, db_id, coll_id):
    items = api.get(f"/api/collection/{coll_id}/items?models=card")
    items = items.get("data", items) if isinstance(items, dict) else items
    have = {i["name"]: i["id"] for i in items}
    ids = []
    for name, sql, display, viz, tags in CARDS:
        if name in have:
            ids.append(have[name])
            continue
        log(f"вопрос «{name}»")
        card = api.post("/api/card", {
            "name": name, "type": "question", "display": display, "visualization_settings": viz,
            "collection_id": coll_id,
            "dataset_query": {"type": "native", "database": db_id,
                              "native": {"query": sql, "template-tags": tags}},
        })
        ids.append(card["id"])
    return ids


def ensure_dashboard(api, coll_id, card_ids):
    items = api.get(f"/api/collection/{coll_id}/items?models=dashboard")
    items = items.get("data", items) if isinstance(items, dict) else items
    dash_id = next((i["id"] for i in items if i["name"] == DASHBOARD), None)
    if dash_id is None:
        log(f"дашборд «{DASHBOARD}»")
        dash_id = api.post("/api/dashboard", {
            "name": DASHBOARD, "collection_id": coll_id,
            "description": "Экземпляры процессов ERA Conductor по статусам и определениям"})["id"]
    dash = api.get(f"/api/dashboard/{dash_id}")
    have = dash.get("dashcards") or []
    placed = {d.get("card_id") for d in have}
    # Карточки, которых ещё нет на дашборде (при обновлении стенда - новые вопросы 0.12.0).
    # Существующие карточки передаются как есть: PUT заменяет весь набор карточек.
    new = [(cid, pos) for cid, pos in zip(card_ids, LAYOUT) if cid not in placed]
    if not new:
        return dash_id
    if have:
        log(f"дашборд «{DASHBOARD}»: новые вопросы ({len(new)})")
    keep = [{k: d.get(k) for k in ("id", "card_id", "row", "col", "size_x", "size_y",
                                    "parameter_mappings", "visualization_settings", "series")}
            for d in have]
    api.put(f"/api/dashboard/{dash_id}", {"dashcards": keep + [
        {"id": -(n + 1), "card_id": cid, "row": row, "col": col, "size_x": sx, "size_y": sy,
         "parameter_mappings": [], "visualization_settings": {}}
        for n, (cid, (row, col, sx, sy)) in enumerate(new)]})
    return dash_id


def rest(method, path, body=None):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(OPERATON_REST + path, data=data, method=method,
                                 headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=60) as r:
        raw = r.read()
    return json.loads(raw) if raw.strip() else None


def demo_processes():
    """Демо-экземпляры процессов, только если история Operaton пуста (повторно не создаются)."""
    if not DEMO_PROCESSES:
        return
    try:
        if rest("GET", "/history/process-instance/count")["count"] > 0:
            return
        keys = {d["key"] for d in rest("GET", "/process-definition?latestVersion=true")}
    except Exception as e:  # Conductor недоступен - дашборд просто пуст
        log(f"демо-процессы пропущены: {e}")
        return
    started = []
    for key, n in (("docReview", 4), ("docParent", 2)):
        if key not in keys:
            continue
        for i in range(n):
            pi = rest("POST", f"/process-definition/key/{key}/start",
                      {"businessKey": f"analyst-demo-{key}-{i + 1}"})
            started.append((key, pi["id"]))
    review = [pid for key, pid in started if key == "docReview"]
    if review:
        rest("DELETE", f"/process-instance/{review[-1]}?skipCustomListeners=true")
    log(f"демо-процессы Conductor: запущено {len(started)}, прервано {1 if review else 0}")


DEMO_ASSIGNEES = [u for u in os.environ.get("ANALYST_DEMO_ASSIGNEES", "iivanov,ppetrov").split(",")
                  if u.strip()]


def demo_assignees():
    """Демо для «Мои задачи в ERA Conductor»: по одной открытой задаче на каждого из
    ANALYST_DEMO_ASSIGNEES, если у него ещё нет ни одной (повторно не переназначается)."""
    if not DEMO_PROCESSES or not DEMO_ASSIGNEES:
        return
    try:
        free = rest("GET", "/task?unassigned=true&sortBy=created&sortOrder=asc") or []
        done = []
        for user in (u.strip() for u in DEMO_ASSIGNEES):
            if rest("GET", f"/task/count?assignee={user}")["count"] > 0 or not free:
                continue
            task = free.pop(0)
            rest("POST", f"/task/{task['id']}/assignee", {"userId": user})
            done.append(user)
    except Exception as e:  # Conductor недоступен - вопрос просто пуст
        log(f"демо-назначение задач пропущено: {e}")
        return
    if done:
        log(f"демо-задачи назначены: {', '.join(done)}")


def main():
    api = Api()
    demo_processes()
    demo_assignees()
    wait_ready(api)
    authenticate(api)
    groups = api.get("/api/permissions/group")
    all_users = next(g["id"] for g in groups if g.get("magic_group_type") == "all-internal-users")
    viewers = ensure_group(api, VIEWERS)
    db_id = ensure_database(api)
    coll_id = ensure_collection(api)
    set_permissions(api, all_users, viewers, db_id, coll_id)
    card_ids = ensure_cards(api, db_id, coll_id)
    dash_id = ensure_dashboard(api, coll_id, card_ids)
    log(f"готово: источник {db_id}, коллекция {coll_id}, дашборд {dash_id} ({MB}/dashboard/{dash_id})")


if __name__ == "__main__":
    main()
