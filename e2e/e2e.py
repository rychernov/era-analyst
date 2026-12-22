#!/usr/bin/env python3
"""ERA Analyst 0.13.0: сквозная проверка входа через ERA Guardian на работающем стенде.

Нужны Python 3.10+ и Playwright (`pip install playwright && playwright install chromium`),
браузер должен открывать https://analyst.<домен>/ (на сервере проверки - через SSH-туннель
к порту 443). Пароль демо-пользователей - ERA_E2E_PASSWORD (по умолчанию из файла секрета стенда
secrets/era_ldap_demo_password).

    python3 e2e.py [--domain localhost]

0.14.0: домен по умолчанию - ERA_E2E_BASE_DOMAIN (иначе localhost). ERA_E2E_CONNECT=<IP> - браузер
соединяется с этим адресом для <домен> и *.<домен> (имя в TLS и Host не меняется) - например
127.0.0.1 при SSH-туннеле к порту 443, если публичный адрес стенда закрыт межсетевым экраном.

Проверяется:
  1. IIvanov (RBPA_ANALYST_ADMIN) входит, он администратор, имя из токена;
  2. PPetrov (RBPA_ANALYST_VIEWERS) входит, не администратор, админ-API закрыт (403),
     демо-вопрос выполняется;
  3. OOther (нет групп Analyst) получает отказ с текстом на русском;
  4. выход из Analyst завершает сеанс Guardian: Conductor снова просит войти;
  5. выход из Conductor завершает сеанс Analyst (back-channel logout);
  6. переключатель темы на странице входа не уводит на Guardian (нет 401);
  7. вход по паролю выключен (POST /api/session -> 401);
  8. 0.12.0, текущий пользователь в SQL (вопросы «Текущий пользователь» и «Мои задачи в ERA Conductor»
     из analyst-init): IIvanov и PPetrov видят каждый свой логин и email; подмена значения через API
     (параметр запроса и значение по умолчанию в ad-hoc SQL) не проходит; при включённом кеше
     повторный запрос возвращает свой результат из кеша, а другой пользователь чужого кеша не получает;
     у пользователя без сохранённого логина ERA Guardian (не входил после обновления; e2e убирает
     era_login из login_attributes PPetrov через API администратора) вопрос отказывает с понятной
     ошибкой, после повторного входа значения снова свои; публичная ссылка на такой вопрос отказывает
     с сообщением на русском. Кеш и публичный доступ возвращаются в исходное состояние.
  9. 0.13.0, версия: era-version в /api/session/properties совпадает с версией стенда
     (ERA_E2E_VERSION или файл VERSION в корне репозитория), окно «О ERA Analyst» показывает её,
     а версия Metabase (version.tag) остаётся версией исходного проекта.
Код возврата 0 - все проверки прошли.
"""
import argparse
import asyncio
import json
import os
import sys

from playwright.async_api import async_playwright

def demo_password():
    """Пароль демо-пользователей: ERA_E2E_PASSWORD или stand/secrets/era_ldap_demo_password."""
    if os.environ.get("ERA_E2E_PASSWORD"):
        return os.environ["ERA_E2E_PASSWORD"]
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "secrets", "era_ldap_demo_password")
    try:
        with open(path, encoding="utf-8") as f:
            return f.read().strip()
    except OSError:
        sys.exit("задайте ERA_E2E_PASSWORD (пароль демо-пользователей стенда)")


PW = demo_password()


def stand_version():
    """Версия стенда: ERA_E2E_VERSION или файл VERSION в корне репозитория."""
    if os.environ.get("ERA_E2E_VERSION"):
        return os.environ["ERA_E2E_VERSION"].strip()
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "VERSION")
    try:
        with open(path, encoding="utf-8") as f:
            return f.read().strip()
    except OSError:
        sys.exit("задайте ERA_E2E_VERSION (версия стенда) или положите файл VERSION")


async def version_checks(pg):
    """0.13.0: версия ERA Analyst в API и в окне «О ERA Analyst» - версия стенда."""
    want = stand_version()
    r = await api(pg, "/api/session/properties")
    props = json.loads(r["body"]) if r["status"] == 200 else {}
    check("0.13: era-version в /api/session/properties = версия стенда",
          props.get("era-version") == want, f"{props.get('era-version')!r}, стенд {want}")
    tag = (props.get("version") or {}).get("tag", "")
    check("0.13: version.tag - версия Metabase", tag.startswith("v0."), tag)
    await pg.click("[data-testid='app-switcher-target']")
    await pg.wait_for_timeout(700)
    await pg.get_by_text("Справка").hover()
    await pg.wait_for_timeout(800)
    await pg.get_by_role("menuitem", name="О ERA Analyst").click()
    await pg.wait_for_timeout(1500)
    shown = await pg.locator("[data-testid='era-version']").inner_text()
    check("0.13: «О ERA Analyst» показывает версию стенда", shown.strip().endswith(" " + want), shown)
    await pg.keyboard.press("Escape")
failed = []


def check(name, ok, detail=""):
    print(("ok   " if ok else "FAIL ") + name + (f" ({detail})" if detail else ""))
    if not ok:
        failed.append(name)


async def api(pg, path, method="GET", body=None):
    return await pg.evaluate(
        """([p, m, b]) => fetch(p, {method: m, headers: {'Content-Type': 'application/json'},
              body: b}).then(async r => ({status: r.status, body: await r.text()}))""",
        [path, method, body],
    )


def body(r):
    try:
        return json.loads(r["body"])
    except ValueError:
        return {}


def rows_of(r):
    return (body(r).get("data") or {}).get("rows")


async def card_id(pg, name):
    cards = body(await api(pg, "/api/card?f=all"))
    return next((c["id"] for c in cards if c.get("name") == name and not c.get("archived")), None)


async def cached_run(pg, path, tries=20):
    """Повтор вопроса, пока ответ не придёт из кеша: Metabase сохраняет результат в кеш после ответа.
    Стратегия ttl считает срок по среднему времени выполнения; у запроса, который ещё ни разу
    не выполнялся (чистая установка), Metabase записывает среднее с задержкой около 10 с, и до
    этого результат в кеш не попадает. Поэтому ждём до 30 с."""
    r = None
    for _ in range(tries):
        await pg.wait_for_timeout(1500)
        r = await api(pg, path, "POST", "{}")
        if body(r).get("cached"):
            break
    return r


SPOOF = [{"id": "era-era_user_login", "type": "category", "value": "iivanov",
          "target": ["variable", ["template-tag", "era_user_login"]]},
         {"id": "spoof-email", "type": "category", "value": "ivanov@corp.example.com",
          "target": ["variable", ["template-tag", {"id": "era-era_user_email"}]]}]
RU_SPOOF = "передавать их значения в запросе нельзя"
RU_PUBLIC = "не работает по публичной ссылке"
RU_NO_LOGIN = "пока неизвестен: выйдите и один раз войдите"


async def current_user_checks(new, analyst):
    """0.12.0: {{era_user_login}}/{{era_user_email}} у двух пользователей, подмена, кеш, публичная ссылка."""
    ca, cb = await new(), await new()
    adm = await sso_login(ca, analyst + "/", "IIvanov")
    me_card = await card_id(adm, "Текущий пользователь")
    tasks_card = await card_id(adm, "Мои задачи в ERA Conductor")
    check("0.12: демо-вопросы с текущим пользователем есть", bool(me_card and tasks_card),
          f"{me_card}, {tasks_card}")
    if not (me_card and tasks_card):
        await ca.close(); await cb.close()
        return
    prev = body(await api(adm, "/api/cache?model=root")).get("data") or []
    await api(adm, "/api/cache", "PUT", json.dumps({"model": "root", "model_id": 0, "strategy": {
        "type": "ttl", "multiplier": 100000, "min_duration_ms": 0}}))
    try:
        q = f"/api/card/{me_card}/query"
        r1 = await api(adm, q, "POST", "{}")
        r2 = await cached_run(adm, q)
        ivanov_cached = body(r2).get("cached")
        check("0.12: IIvanov видит свой логин и email",
              rows_of(r1) == [["iivanov", "ivanov@corp.example.com"]], str(rows_of(r1)))
        check("0.12: IIvanov: повтор из кеша - свой результат",
              bool(ivanov_cached) and rows_of(r2) == rows_of(r1), str(ivanov_cached))
        r = await api(adm, f"/api/card/{tasks_card}/query", "POST", "{}")
        check("0.12: IIvanov: «Мои задачи» выполняется", body(r).get("status") == "completed",
              f"задач: {len(rows_of(r) or [])}")
        db = body(await api(adm, f"/api/card/{me_card}")).get("database_id")
        r = await api(adm, "/api/dataset", "POST", json.dumps({
            "database": db, "type": "native", "native": {
                "query": "SELECT CAST({{era_user_login}} AS text) AS login",
                "template-tags": {"era_user_login": {"id": "spoof", "name": "era_user_login",
                                                     "display-name": "x", "type": "text",
                                                     "default": "ppetrov"}}}}))
        check("0.12: значение по умолчанию в ad-hoc SQL заменяется на своё", rows_of(r) == [["iivanov"]],
              str(rows_of(r)))
        r = await api(adm, "/api/dataset", "POST", json.dumps({
            "database": db, "type": "native", "parameters": SPOOF[:1], "native": {
                "query": "SELECT CAST({{era_user_login}} AS text) AS login",
                "template-tags": {"era_user_login": {"id": "era-era_user_login", "name": "era_user_login",
                                                     "display-name": "x", "type": "text"}}}}))
        check("0.12: значение era_user_login в параметрах ad-hoc запроса отклонено",
              body(r).get("status") == "failed" and RU_SPOOF in (body(r).get("error") or ""),
              (body(r).get("error") or r["body"])[:120])

        usr = await sso_login(cb, analyst + "/", "PPetrov")
        r1 = await api(usr, q, "POST", "{}")
        r2 = await cached_run(usr, q)
        check("0.12: PPetrov видит свой логин и email, а не кеш IIvanov",
              rows_of(r1) == [["ppetrov", "petrov@corp.example.com"]]
              and body(r1).get("cached") != ivanov_cached,
              f"{rows_of(r1)}, cached={body(r1).get('cached')}")
        check("0.12: PPetrov: повтор из кеша - свой результат",
              bool(body(r2).get("cached")) and rows_of(r2) == rows_of(r1), str(rows_of(r2)))
        r = await api(usr, q, "POST", json.dumps({"parameters": SPOOF}))
        # у вопроса нет параметров для этих переменных - Metabase отбрасывает чужие параметры,
        # и значения остаются своими
        check("0.12: подмена логина и email в параметрах вопроса не проходит",
              rows_of(r) == [["ppetrov", "petrov@corp.example.com"]] and "iivanov" not in r["body"]
              and "ivanov@" not in r["body"], str(rows_of(r)) if rows_of(r) else r["body"][:120])
        r = await api(usr, f"/api/card/{tasks_card}/query", "POST", "{}")
        check("0.12: PPetrov: «Мои задачи» выполняется", body(r).get("status") == "completed",
              f"задач: {len(rows_of(r) or [])}")

        # «не входил после обновления»: логина ERA Guardian в login_attributes нет (как у пользователя,
        # который вошёл последний раз до 0.12.0) - понятная ошибка; после повторного входа - свои значения
        uid = body(await api(usr, "/api/user/current")).get("id")
        attrs = body(await api(adm, f"/api/user/{uid}")).get("login_attributes") or {}
        await api(adm, f"/api/user/{uid}", "PUT", json.dumps(
            {"login_attributes": {k: v for k, v in attrs.items() if k != "era_login"}}))
        cleared = "era_login" not in (body(await api(adm, f"/api/user/{uid}")).get("login_attributes") or {})
        r = await api(usr, q, "POST", "{}")
        check("0.12: PPetrov не входил после обновления - понятная ошибка",
              cleared and body(r).get("status") == "failed" and RU_NO_LOGIN in (body(r).get("error") or "")
              and "ppetrov" not in r["body"],
              f"cleared={cleared}, " + (body(r).get("error") or r["body"])[:120])
        await cb.close()
        cb = await new()
        usr = await sso_login(cb, analyst + "/", "PPetrov")
        r = await api(usr, q, "POST", "{}")
        check("0.12: PPetrov после повторного входа видит свой логин и email",
              rows_of(r) == [["ppetrov", "petrov@corp.example.com"]]
              and (body(await api(adm, f"/api/user/{uid}")).get("login_attributes") or {}).get("era_login") == "ppetrov",
              str(rows_of(r)) if rows_of(r) else r["body"][:120])

        share = body(await api(adm, "/api/setting/enable-public-sharing"))
        await api(adm, "/api/setting/enable-public-sharing", "PUT", json.dumps({"value": True}))
        try:
            uuid = body(await api(adm, f"/api/card/{me_card}/public_link", "POST")).get("uuid")
            anon = await (await new()).new_page()
            await anon.goto(analyst + "/auth/login?logged_out=1", wait_until="domcontentloaded")
            # enable-public-sharing включается на одной реплике Analyst; остальные видят новое значение
            # после обновления кеша настроек (до минуты) и до того отвечают «Публичный доступ по ссылке
            # не включён» (на странице - общее «Произошла ошибка»). Повтор до 90 с.
            for _ in range(30):
                r = await api(anon, f"/api/public/card/{uuid}/query")
                if RU_PUBLIC in r["body"]:
                    break
                await asyncio.sleep(3)
            check("0.12: публичная ссылка отказывает по-русски",
                  bool(uuid) and RU_PUBLIC in r["body"] and "ivanov@" not in r["body"],
                  r["body"][:160])
            await anon.context.close()
        finally:
            await api(adm, f"/api/card/{me_card}/public_link", "DELETE")
            await api(adm, "/api/setting/enable-public-sharing", "PUT",
                      json.dumps({"value": share if isinstance(share, bool) else False}))
    finally:
        if prev:
            await api(adm, "/api/cache", "PUT", json.dumps(
                {"model": "root", "model_id": 0, "strategy": prev[0]["strategy"]}))
        else:
            await api(adm, "/api/cache", "DELETE", json.dumps({"model": "root", "model_id": [0]}))
        await ca.close()
        await cb.close()


async def sso_login(ctx, url, user):
    pg = await ctx.new_page()
    await pg.goto(url, wait_until="networkidle")
    await pg.wait_for_timeout(1000)
    if await pg.locator("#username").count():
        await pg.fill("#username", user)
        await pg.fill("#password", PW)
        await pg.press("#password", "Enter")
        await pg.wait_for_load_state("networkidle")
        await pg.wait_for_timeout(2500)
    return pg


async def main(domain):
    analyst, conductor = f"https://analyst.{domain}", f"https://conductor.{domain}"
    async with async_playwright() as p:
        args = ["--ignore-certificate-errors"]
        connect = os.environ.get("ERA_E2E_CONNECT", "").strip()
        if connect:
            args.append(f"--host-resolver-rules=MAP *.{domain} {connect},MAP {domain} {connect}")
        b = await p.chromium.launch(args=args)
        new = lambda: b.new_context(ignore_https_errors=True, locale="ru-RU")

        await current_user_checks(new, analyst)

        c = await new()
        pg = await sso_login(c, analyst + "/", "IIvanov")
        r = await api(pg, "/api/user/current")
        u = json.loads(r["body"]) if r["status"] == 200 else {}
        check("IIvanov: вход и администратор", u.get("is_superuser") is True, u.get("email", r["status"]))
        check("IIvanov: имя из токена", u.get("first_name") == "Иван" and u.get("last_name") == "Иванов")
        await version_checks(pg)
        cond = await sso_login(c, conductor + "/", "IIvanov")
        await pg.bring_to_front()
        await pg.click("[data-testid='app-switcher-target']")
        await pg.wait_for_timeout(500)
        await pg.get_by_text("Выйти").click()
        await pg.wait_for_timeout(6000)
        check("выход из Analyst -> страница входа", "/auth/login?logged_out=1" in pg.url, pg.url)
        await cond.goto(conductor + "/", wait_until="networkidle")
        await cond.wait_for_timeout(2000)
        check("выход из Analyst завершил сеанс Guardian", "/protocol/openid-connect/auth" in cond.url)
        await c.close()

        c = await new()
        pg = await sso_login(c, analyst + "/", "PPetrov")
        r = await api(pg, "/api/user/current")
        u = json.loads(r["body"]) if r["status"] == 200 else {}
        check("PPetrov: вход, не администратор", r["status"] == 200 and u.get("is_superuser") is False)
        check("PPetrov: /api/permissions/group закрыт", (await api(pg, "/api/permissions/group"))["status"] == 403)
        r = await api(pg, "/api/card/1/query", "POST", "{}")
        check("PPetrov: демо-вопрос выполняется", r["status"] in (200, 202) and '"completed"' in r["body"])
        cond = await sso_login(c, conductor + "/", "PPetrov")
        await cond.goto(conductor + "/logout", wait_until="networkidle")
        await cond.wait_for_timeout(4000)
        check("выход из Conductor завершил сеанс Analyst", (await api(pg, "/api/user/current"))["status"] == 401)
        await c.close()

        c = await new()
        pg = await sso_login(c, analyst + "/", "OOther")
        text = await pg.inner_text("body")
        check("OOther: отказ", "era_error=no_access" in pg.url and "не входит ни в одну группу" in text, pg.url)
        await c.close()

        c = await new()
        pg = await c.new_page()
        await pg.goto(analyst + "/auth/login?logged_out=1", wait_until="networkidle")
        await pg.get_by_role("button", name="Тёмная тема").click()
        await pg.wait_for_timeout(1500)
        check("тема на странице входа без ухода на Guardian", pg.url.startswith(analyst + "/auth/login"), pg.url)
        r = await api(pg, "/api/session", "POST", json.dumps({"username": "ivanov@corp.example.com", "password": PW}))
        check("вход по паролю выключен", r["status"] == 401, r["body"][:80])
        await c.close()
        await b.close()
    print("итог:", "все проверки прошли" if not failed else f"не прошло {len(failed)}")
    return 0 if not failed else 1


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--domain", default=os.environ.get("ERA_E2E_BASE_DOMAIN") or "localhost")
    sys.exit(asyncio.run(main(ap.parse_args().domain)))
