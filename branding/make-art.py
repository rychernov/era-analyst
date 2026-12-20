#!/usr/bin/env python3
"""Иллюстрация страницы входа ERA Analyst (светлая и тёмная).

Та же система, что у art-guardian (тема Keycloak 0.8.0): поле 752x900, группа со сдвигом skewY(-8),
карточки со «стопкой» (подложка смещена на 7 px), обводка 1.6 px, линии 2.6 px, акцентные точки r=6.
Вместо схемы компонентов — дашборд: столбцы, линия и показатель. Цвета ERA Analyst (брендбук 2.0.2):
акцент #1D4ED8 / #93C5FD, графика #2563EB / #3B82F6.

    python3 make-art.py <каталог>
"""
import sys
from pathlib import Path

THEMES = {
    "light": dict(card="#FFFFFF", under="#E2E8F0", line="#94A3B8", acc="#1D4ED8", gfx="#2563EB",
                  soft="#BFDBFE", muted="#CBD5E1"),
    "dark": dict(card="#1E304C", under="#243B5C", line="#67809F", acc="#93C5FD", gfx="#3B82F6",
                 soft="#1E3A8A", muted="#354765"),
}


def card(c, x, y, w, h, body):
    return (f'<g transform="translate({x} {y})">'
            f'<rect x="0" y="7" width="{w}" height="{h}" rx="16" fill="{c["under"]}" stroke="{c["line"]}" stroke-width="1.6"/>'
            f'<rect x="0" y="0" width="{w}" height="{h}" rx="16" fill="{c["card"]}" stroke="{c["line"]}" stroke-width="1.6"/>'
            f'{body}</g>')


def bars(c):
    hs = [62, 96, 78, 132, 110, 150]
    out = []
    for i, h in enumerate(hs):
        x = 34 + i * 40
        fill = c["gfx"] if i == len(hs) - 1 else c["soft"]
        out.append(f'<rect x="{x}" y="{196 - h}" width="24" height="{h}" rx="5" fill="{fill}"/>')
    out.append(f'<path d="M26 204H282" stroke="{c["line"]}" stroke-width="2.6" stroke-linecap="round"/>')
    out.append(f'<rect x="26" y="22" width="92" height="10" rx="5" fill="{c["muted"]}"/>')
    return "".join(out)


def line(c):
    pts = [(28, 118), (70, 96), (112, 104), (154, 70), (196, 78), (238, 40)]
    d = "M" + " L".join(f"{x} {y}" for x, y in pts)
    area = d + " L238 140 L28 140Z"
    dots = "".join(f'<circle cx="{x}" cy="{y}" r="6" fill="{c["gfx"]}"/>' for x, y in pts[-1:])
    return (f'<rect x="26" y="20" width="72" height="10" rx="5" fill="{c["muted"]}"/>'
            f'<path d="{area}" fill="{c["soft"]}" opacity=".55"/>'
            f'<path d="{d}" stroke="{c["acc"]}" stroke-width="3.4" fill="none" stroke-linecap="round" stroke-linejoin="round"/>'
            f'<path d="M26 148H242" stroke="{c["line"]}" stroke-width="2.6" stroke-linecap="round"/>{dots}')


def kpi(c):
    return (f'<rect x="24" y="22" width="64" height="10" rx="5" fill="{c["muted"]}"/>'
            f'<rect x="24" y="48" width="112" height="26" rx="8" fill="{c["acc"]}"/>'
            f'<path d="M24 98l18-14 14 8 22-20" stroke="{c["gfx"]}" stroke-width="3.4" fill="none" stroke-linecap="round" stroke-linejoin="round"/>'
            f'<circle cx="78" cy="72" r="6" fill="{c["gfx"]}"/>')


def donut(c):
    r = 46
    import math
    circ = 2 * math.pi * r
    return (f'<rect x="22" y="20" width="56" height="10" rx="5" fill="{c["muted"]}"/>'
            f'<g transform="translate(92 98) rotate(-90)">'
            f'<circle r="{r}" fill="none" stroke="{c["soft"]}" stroke-width="18"/>'
            f'<circle r="{r}" fill="none" stroke="{c["gfx"]}" stroke-width="18" stroke-dasharray="{circ * .62:.2f} {circ:.2f}" stroke-linecap="round"/>'
            f'</g>')


def art(c):
    conn = [(-80, -96, -56), (110, -96, -56), (-130, 119, 156), (112, 63, 156)]
    parts = [
        # связи между карточками, как у art-guardian
        "".join(f'<path d="M{x} {y1}L{x} {y2}" stroke="{c["line"]}" stroke-width="2.6" fill="none" stroke-linecap="round"/>'
                f'<circle cx="{x}" cy="{(y1 + y2) / 2:g}" r="6" fill="{c["gfx"]}"/>' for x, y1, y2 in conn),
        card(c, -154, -330, 308, 226, bars(c)),
        card(c, -262, -56, 268, 168, line(c)),
        card(c, 26, -56, 186, 112, kpi(c)),
        card(c, -222, 156, 184, 180, donut(c)),
        card(c, -14, 156, 252, 112,
             f'<rect x="24" y="24" width="140" height="10" rx="5" fill="{c["muted"]}"/>'
             f'<rect x="24" y="48" width="204" height="10" rx="5" fill="{c["soft"]}"/>'
             f'<rect x="24" y="72" width="160" height="10" rx="5" fill="{c["soft"]}"/>'),
    ]
    return ('<svg xmlns="http://www.w3.org/2000/svg" width="752" height="900" viewBox="688 0 752 900">'
            '<g transform="translate(1064 450) skewY(-8)">' + "".join(parts) + '</g></svg>\n')


def main():
    out = Path(sys.argv[1] if len(sys.argv) > 1 else ".")
    for name, c in THEMES.items():
        (out / f"art-analyst-{name}.svg").write_text(art(c), encoding="utf-8")


if __name__ == "__main__":
    main()
