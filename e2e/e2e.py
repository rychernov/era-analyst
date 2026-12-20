#!/usr/bin/env python3
"""ERA Analyst 0.11.0: сквозная проверка входа через ERA Guardian на работающем стенде.

Нужны Python 3.10+ и Playwright (`pip install playwright && playwright install chromium`),
браузер должен открывать https://analyst.<домен>/ (на сервере проверки - через SSH-туннель
к порту 443). Пароль демо-пользователей - ERA_E2E_PASSWORD (по умолчанию из файла секрета стенда
secrets/era_ldap_demo_password).

    python3 e2e.py [--domain localhost]

Проверяется:
  1. IIvanov (RBPA_ANALYST_ADMIN) входит, он администратор, имя из токена;
  2. PPetrov (RBPA_ANALYST_VIEWERS) входит, не администратор, админ-API закрыт (403),
     демо-вопрос выполняется;
  3. OOther (нет групп Analyst) получает отказ с текстом на русском;
  4. выход из Analyst завершает сеанс Guardian: Conductor снова просит войти;
  5. выход из Conductor завершает сеанс Analyst (back-channel logout);
  6. переключатель темы на странице входа не уводит на Guardian (нет 401);
  7. вход по паролю выключен (POST /api/session -> 401).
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
        b = await p.chromium.launch(args=["--ignore-certificate-errors"])
        new = lambda: b.new_context(ignore_https_errors=True, locale="ru-RU")

        c = await new()
        pg = await sso_login(c, analyst + "/", "IIvanov")
        r = await api(pg, "/api/user/current")
        u = json.loads(r["body"]) if r["status"] == 200 else {}
        check("IIvanov: вход и администратор", u.get("is_superuser") is True, u.get("email", r["status"]))
        check("IIvanov: имя из токена", u.get("first_name") == "Иван" and u.get("last_name") == "Иванов")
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
    ap.add_argument("--domain", default="localhost")
    sys.exit(asyncio.run(main(ap.parse_args().domain)))
