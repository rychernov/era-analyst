#!/usr/bin/env python3
"""Логотип ERA <Компонент> по системе логотипов ERA 2.0.2.

Inter (stand/keycloak/themes/era/login/resources/fonts/Inter.ttf), opsz 14, кегль 32,
базовая линия y=31: «ERA» — 700 с x=1, имя компонента — 600 с x=73.344, кернинг
HarfBuzz. Ширина холста — округлённая ширина строки + 3. Тот же расчёт
воспроизводит logo-guardian-light.svg и logo-observer-light.svg.

  python3 make-logo.py Analyst '#1D4ED8' '#93C5FD' out/
Зависимости: fonttools, uharfbuzz.
"""
import io, os, sys
import uharfbuzz as hb
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen

FONT = os.path.join(os.path.dirname(__file__), '../../keycloak/themes/era/login/resources/fonts/Inter.ttf')
S = 32 / 2048


def fmt(v):
    t = ('%.3f' % v).rstrip('0').rstrip('.')
    return '0' if t == '-0' else t


def instance(weight):
    f = instancer.instantiateVariableFont(TTFont(FONT), {'wght': weight, 'opsz': 14})
    buf = io.BytesIO(); f.save(buf)
    return f, buf.getvalue()


def shape(word, x0, weight):
    f, data = instance(weight)
    hbf = hb.Font(hb.Face(data))
    b = hb.Buffer(); b.add_str(word); b.guess_segment_properties(); hb.shape(hbf, b, {'kern': True})
    gs = f.getGlyphSet(); order = f.getGlyphOrder()
    pen = SVGPathPen(gs, ntos=fmt); x = x0
    for info, pos in zip(b.glyph_infos, b.glyph_positions):
        gs[order[info.codepoint]].draw(TransformPen(pen, (S, 0, 0, -S, x + pos.x_offset * S, 31)))
        x += pos.x_advance * S
    return pen.getCommands(), x


def logo(name, era_fill, name_fill):
    era, _ = shape('ERA', 1, 700)
    word, end = shape(name, 73.344, 600)
    w = int(round(end)) + 3
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="42" viewBox="0 0 {w} 42">'
            f'<title>ERA {name}</title><path fill="{era_fill}" d="{era}"/><path fill="{name_fill}" d="{word}"/></svg>')


E = 'M10 8h12v3.2h-8.4v3.3h7.6v3.1h-7.6v3.2H22V24H10Z'

if __name__ == '__main__':
    name, light, dark, mark_dark, out = sys.argv[1:6]
    low = name.lower()
    files = {
        f'logo-{low}-light.svg': logo(name, '#0F172A', light),
        f'logo-{low}-dark.svg': logo(name, '#FFFFFF', dark),
        f'mark-{low}-light.svg': f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32"><title>ERA {name}</title><rect fill="{light}" width="32" height="32" rx="7"/><path fill="#fff" d="{E}"/></svg>',
        f'mark-{low}-dark.svg': f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32"><title>ERA {name}</title><rect fill="{mark_dark}" width="32" height="32" rx="7"/><path fill="#0F172A" d="{E}"/></svg>',
        f'favicon-{low}.svg': f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32"><style>.b{{fill:{light}}}.e{{fill:#fff}}@media (prefers-color-scheme:dark){{.b{{fill:{mark_dark}}}.e{{fill:#0F172A}}}}</style><rect class="b" width="32" height="32" rx="7"/><path class="e" d="{E}"/></svg>',
    }
    for fn, svg in files.items():
        with open(os.path.join(out, fn), 'w', encoding='utf-8') as fh:
            fh.write(svg + '\n')
        print(fn)
