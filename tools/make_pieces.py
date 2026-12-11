#!/usr/bin/env python3
"""Rasterizes tools/svg/*.svg to src/main/resources/pieces/<c><t>.png (128x128, transparent).
The plugin draws these onto map items at runtime. Needs Pillow + numpy.
Run from the repo root:  python3 tools/make_pieces.py
"""
import math, os, re
import xml.etree.ElementTree as ET
import numpy as np
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SVG_DIR = os.path.join(ROOT, "tools", "svg")
OUT = os.path.join(ROOT, "src", "main", "resources", "pieces")
SIZE = 128

NUM = re.compile(r'[-+]?(?:\d*\.\d+|\d+\.?)(?:[eE][-+]?\d+)?')
ARGC = dict(M=2, L=2, H=1, V=1, C=6, S=4, Q=4, T=2, A=7, Z=0)


def arc_points(x1, y1, rx, ry, phi, fa, fs, x2, y2):
    if rx == 0 or ry == 0:
        return [(x2, y2)]
    phi = math.radians(phi)
    cp, sp = math.cos(phi), math.sin(phi)
    dx, dy = (x1 - x2) / 2, (y1 - y2) / 2
    x1p, y1p = cp * dx + sp * dy, -sp * dx + cp * dy
    rx, ry = abs(rx), abs(ry)
    lam = x1p ** 2 / rx ** 2 + y1p ** 2 / ry ** 2
    if lam > 1:
        s = math.sqrt(lam)
        rx *= s
        ry *= s
    num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p
    den = rx * rx * y1p * y1p + ry * ry * x1p * x1p
    co = math.sqrt(max(0, num / den)) if den else 0
    if fa == fs:
        co = -co
    cxp, cyp = co * rx * y1p / ry, -co * ry * x1p / rx
    cx = cp * cxp - sp * cyp + (x1 + x2) / 2
    cy = sp * cxp + cp * cyp + (y1 + y2) / 2

    def ang(ux, uy, vx, vy):
        return math.atan2(ux * vy - uy * vx, ux * vx + uy * vy)

    th1 = ang(1, 0, (x1p - cxp) / rx, (y1p - cyp) / ry)
    dth = ang((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry)
    if not fs and dth > 0:
        dth -= 2 * math.pi
    elif fs and dth < 0:
        dth += 2 * math.pi
    n = max(8, int(abs(dth) / (math.pi / 2) * 14))
    pts = []
    for i in range(1, n + 1):
        t = th1 + dth * i / n
        pts.append((cp * rx * math.cos(t) - sp * ry * math.sin(t) + cx,
                    sp * rx * math.cos(t) + cp * ry * math.sin(t) + cy))
    return pts


def parse_path(d):
    toks = re.findall(r'[MmLlHhVvCcSsQqTtAaZz]|' + NUM.pattern, d)
    subs, cur = [], None
    i, cmd = 0, None
    x = y = sx = sy = 0.0
    lastc = None
    while i < len(toks):
        if re.match(r'[A-Za-z]', toks[i]):
            cmd = toks[i]
            i += 1
            if cmd in 'Zz':
                if cur:
                    cur['closed'] = True
                    x, y = sx, sy
                lastc = None
                continue
        up = cmd.upper()
        rel = cmd.islower()
        n = ARGC[up]
        a = [float(t) for t in toks[i:i + n]]
        i += n
        if up == 'M':
            x, y = (x + a[0], y + a[1]) if rel else (a[0], a[1])
            sx, sy = x, y
            cur = {'pts': [(x, y)], 'closed': False}
            subs.append(cur)
            cmd = 'l' if rel else 'L'
            lastc = None
        elif up == 'L':
            x, y = (x + a[0], y + a[1]) if rel else (a[0], a[1])
            cur['pts'].append((x, y))
            lastc = None
        elif up == 'H':
            x = x + a[0] if rel else a[0]
            cur['pts'].append((x, y))
            lastc = None
        elif up == 'V':
            y = y + a[0] if rel else a[0]
            cur['pts'].append((x, y))
            lastc = None
        elif up in 'CS':
            if up == 'C':
                c1 = (x + a[0], y + a[1]) if rel else (a[0], a[1])
                a = a[2:]
            else:
                c1 = (2 * x - lastc[0], 2 * y - lastc[1]) if lastc else (x, y)
            c2 = (x + a[0], y + a[1]) if rel else (a[0], a[1])
            e = (x + a[2], y + a[3]) if rel else (a[2], a[3])
            for k in range(1, 25):
                t = k / 24
                u = 1 - t
                cur['pts'].append((u ** 3 * x + 3 * u * u * t * c1[0] + 3 * u * t * t * c2[0] + t ** 3 * e[0],
                                   u ** 3 * y + 3 * u * u * t * c1[1] + 3 * u * t * t * c2[1] + t ** 3 * e[1]))
            lastc = c2
            x, y = e
        elif up in 'QT':
            if up == 'Q':
                c1 = (x + a[0], y + a[1]) if rel else (a[0], a[1])
                a = a[2:]
            else:
                c1 = (2 * x - lastc[0], 2 * y - lastc[1]) if lastc else (x, y)
            e = (x + a[0], y + a[1]) if rel else (a[0], a[1])
            for k in range(1, 17):
                t = k / 16
                u = 1 - t
                cur['pts'].append((u * u * x + 2 * u * t * c1[0] + t * t * e[0],
                                   u * u * y + 2 * u * t * c1[1] + t * t * e[1]))
            lastc = c1
            x, y = e
        elif up == 'A':
            e = (x + a[5], y + a[6]) if rel else (a[5], a[6])
            cur['pts'].extend(arc_points(x, y, a[0], a[1], a[2], int(a[3]), int(a[4]), e[0], e[1]))
            x, y = e
            lastc = None
    return subs


def color(c):
    if c is None or c == 'none':
        return None
    c = c.lstrip('#')
    if len(c) == 3:
        c = ''.join(ch * 2 for ch in c)
    return tuple(int(c[i:i + 2], 16) for i in (0, 2, 4))


def circle_sub(cx, cy, r):
    return [{'pts': [(cx + r * math.cos(t * math.pi / 32), cy + r * math.sin(t * math.pi / 32)) for t in range(64)],
             'closed': True}]


def render_svg(path, size=SIZE, ss=6):
    root = ET.parse(path).getroot()
    vb = [float(v) for v in root.get('viewBox').split()]
    scale = size * ss / vb[2]
    W = size * ss
    canvas = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    clear = Image.new('RGBA', (W, W), (0, 0, 0, 0))

    def walk(el, st):
        st = dict(st)
        for k in ('fill', 'stroke', 'stroke-width', 'stroke-linecap', 'stroke-linejoin', 'fill-rule'):
            if el.get(k) is not None:
                st[k] = el.get(k)
        tag = el.tag.split('}')[1]
        if tag in ('path', 'circle'):
            subs = parse_path(el.get('d')) if tag == 'path' else \
                circle_sub(float(el.get('cx')), float(el.get('cy')), float(el.get('r')))
            paint(subs, st)
        for ch in el:
            walk(ch, st)

    def paint(subs, st):
        fill = color(st.get('fill', '#000'))
        stroke = color(st.get('stroke', 'none'))
        if fill:
            mask = np.zeros((W, W), dtype=bool)
            evenodd = st.get('fill-rule') == 'evenodd'
            for s in subs:
                if len(s['pts']) < 3:
                    continue
                im = Image.new('L', (W, W), 0)
                ImageDraw.Draw(im).polygon([(px * scale, py * scale) for px, py in s['pts']], fill=255)
                m = np.array(im) > 127
                mask = (mask ^ m) if evenodd else (mask | m)
            layer = Image.new('RGBA', (W, W), fill + (255,))
            canvas.alpha_composite(Image.composite(layer, clear, Image.fromarray((mask * 255).astype('uint8'))))
        if stroke:
            sw = float(st.get('stroke-width', '1')) * scale
            cap = st.get('stroke-linecap', 'butt')
            im = Image.new('L', (W, W), 0)
            dr = ImageDraw.Draw(im)
            r = sw / 2
            for s in subs:
                pts = [(px * scale, py * scale) for px, py in s['pts']]
                if s['closed'] and pts[0] != pts[-1]:
                    pts.append(pts[0])
                for a, b in zip(pts, pts[1:]):
                    dx, dy = b[0] - a[0], b[1] - a[1]
                    L = math.hypot(dx, dy)
                    if L < 1e-6:
                        continue
                    nx, ny = -dy / L * r, dx / L * r
                    dr.polygon([(a[0] + nx, a[1] + ny), (b[0] + nx, b[1] + ny),
                                (b[0] - nx, b[1] - ny), (a[0] - nx, a[1] - ny)], fill=255)
                for k, p in enumerate(pts):
                    end = k == 0 or k == len(pts) - 1
                    if end and not s['closed'] and cap != 'round':
                        continue
                    dr.ellipse([p[0] - r, p[1] - r, p[0] + r, p[1] + r], fill=255)
            layer = Image.new('RGBA', (W, W), stroke + (255,))
            canvas.alpha_composite(Image.composite(layer, clear, im))

    walk(root, {'fill': '#000', 'stroke': 'none'})
    return canvas.resize((size, size), Image.LANCZOS)


def main():
    os.makedirs(OUT, exist_ok=True)
    for c in 'wb':
        for t in 'pnbrqk':
            render_svg(os.path.join(SVG_DIR, f'{c}{t.upper()}.svg')).save(os.path.join(OUT, f'{c}{t}.png'))
    print('wrote', len(os.listdir(OUT)), 'piece images to', OUT)


if __name__ == '__main__':
    main()
