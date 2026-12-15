#!/usr/bin/env python3
"""Turns the Android vector drawables into one resource the iOS app draws its icons from.

Each line of Comma/Design/Lucide.paths is: name, then one group per path separated by ';'.
A group is 'width fill commands', with only absolute M, L, C and Z commands on the 24 unit grid.
Run from ios/: python3 tools/icons.py
"""
import math
import re
import xml.etree.ElementTree as ET
from pathlib import Path

A = "{http://schemas.android.com/apk/res/android}"
SOURCE = Path(__file__).resolve().parents[2] / "android/src/main/res/drawable"
TARGET = Path(__file__).resolve().parents[1] / "Comma/Design/Lucide.paths"
COUNTS = dict(M=2, L=2, H=1, V=1, C=6, S=4, Q=4, T=2, A=7, Z=0)


def arc(x0, y0, rx, ry, turn, large, sweep, x, y):
    """An elliptical arc as cubic curves (the SVG endpoint form)."""
    if rx == 0 or ry == 0 or (x0 == x and y0 == y):
        return [("L", [x, y])]
    phi = math.radians(turn)
    cos, sin = math.cos(phi), math.sin(phi)
    dx, dy = (x0 - x) / 2, (y0 - y) / 2
    x1, y1 = cos * dx + sin * dy, -sin * dx + cos * dy
    rx, ry = abs(rx), abs(ry)
    scale = x1 * x1 / (rx * rx) + y1 * y1 / (ry * ry)
    if scale > 1:
        rx, ry = rx * math.sqrt(scale), ry * math.sqrt(scale)
    top = rx * rx * ry * ry - rx * rx * y1 * y1 - ry * ry * x1 * x1
    k = math.sqrt(max(top, 0) / (rx * rx * y1 * y1 + ry * ry * x1 * x1)) * (-1 if large == sweep else 1)
    cx1, cy1 = k * rx * y1 / ry, -k * ry * x1 / rx
    cx, cy = cos * cx1 - sin * cy1 + (x0 + x) / 2, sin * cx1 + cos * cy1 + (y0 + y) / 2
    start = math.atan2((y1 - cy1) / ry, (x1 - cx1) / rx)
    delta = math.atan2((-y1 - cy1) / ry, (-x1 - cx1) / rx) - start
    if sweep and delta < 0:
        delta += 2 * math.pi
    if not sweep and delta > 0:
        delta -= 2 * math.pi
    pieces = max(1, math.ceil(abs(delta) / (math.pi / 2) - 1e-9))
    step = delta / pieces
    t = 4 / 3 * math.tan(step / 4)
    out = []

    def point(angle, ox=0.0, oy=0.0):
        px, py = rx * (math.cos(angle) + ox), ry * (math.sin(angle) + oy)
        return cos * px - sin * py + cx, sin * px + cos * py + cy

    for i in range(pieces):
        a, b = start + i * step, start + (i + 1) * step
        out.append(("C", [*point(a, -t * math.sin(a), t * math.cos(a)),
                          *point(b, t * math.sin(b), -t * math.cos(b)), *point(b)]))
    out[-1][1][4:] = [x, y]
    return out


def absolute(data):
    """Path data as absolute M, L, C and Z commands."""
    tokens = re.findall(r"[MmLlHhVvCcSsQqTtAaZz]|-?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?", data)
    out, i = [], 0
    x = y = sx = sy = 0.0
    last, control = "", None
    command = ""
    while i < len(tokens):
        if tokens[i].isalpha():
            command = tokens[i]
            i += 1
        elif command in "Mm":
            command = "L" if command == "M" else "l"
        kind, relative = command.upper(), command.islower()
        count = COUNTS[kind]
        if kind == "A":
            # Flags may be written without separators, so read them one character at a time.
            raw = []
            while len(raw) < 7:
                token = tokens[i]
                if len(raw) in (3, 4) and len(token) > 1 and "." not in token[:1]:
                    raw.append(token[0])
                    tokens[i] = token[1:]
                else:
                    raw.append(token)
                    i += 1
            n = [float(v) for v in raw]
        else:
            n = [float(v) for v in tokens[i:i + count]]
            i += count
        ox, oy = (x, y) if relative else (0.0, 0.0)
        if kind == "Z":
            out.append(("Z", []))
            x, y = sx, sy
        elif kind == "M":
            x, y = n[0] + ox, n[1] + oy
            sx, sy = x, y
            out.append(("M", [x, y]))
        elif kind == "L":
            x, y = n[0] + ox, n[1] + oy
            out.append(("L", [x, y]))
        elif kind == "H":
            x = n[0] + ox
            out.append(("L", [x, y]))
        elif kind == "V":
            y = n[0] + oy
            out.append(("L", [x, y]))
        elif kind in "CS":
            if kind == "S":
                first = (2 * x - control[0], 2 * y - control[1]) if last in "CS" and control else (x, y)
                n = [first[0] - ox, first[1] - oy, *n]
            p = [n[0] + ox, n[1] + oy, n[2] + ox, n[3] + oy, n[4] + ox, n[5] + oy]
            control, (x, y) = (p[2], p[3]), (p[4], p[5])
            out.append(("C", p))
        elif kind in "QT":
            if kind == "T":
                q = (2 * x - control[0], 2 * y - control[1]) if last in "QT" and control else (x, y)
                n = [q[0] - ox, q[1] - oy, *n]
            qx, qy, ex, ey = n[0] + ox, n[1] + oy, n[2] + ox, n[3] + oy
            out.append(("C", [x + 2 / 3 * (qx - x), y + 2 / 3 * (qy - y), ex + 2 / 3 * (qx - ex), ey + 2 / 3 * (qy - ey), ex, ey]))
            control, (x, y) = (qx, qy), (ex, ey)
        elif kind == "A":
            ex, ey = n[5] + ox, n[6] + oy
            out += arc(x, y, n[0], n[1], n[2], n[3] != 0, n[4] != 0, ex, ey)
            x, y = ex, ey
        last = kind
    return out


def text(commands, scale, pivot):
    parts = []
    for kind, numbers in commands:
        points = [pivot + (v - pivot) * scale if j % 2 == 0 else v for j, v in enumerate(numbers)]
        parts.append(" ".join([kind] + [f"{v:.3f}".rstrip("0").rstrip(".") for v in points]))
    return " ".join(parts)


def paths(node, scale=1.0, pivot=0.0):
    for child in node:
        if child.tag == "group":
            yield from paths(child, scale * float(child.get(A + "scaleX", 1)), float(child.get(A + "pivotX", pivot)))
        elif child.tag == "path":
            fill = child.get(A + "fillColor", "#00000000")
            filled = len(fill) < 9 or fill[1:3] != "00"
            yield f"{child.get(A + 'strokeWidth', '0')} {'F' if filled else 'S'} {text(absolute(child.get(A + 'pathData')), scale, pivot)}"


lines = [f"{file.stem[3:]}\t{';'.join(paths(ET.parse(file).getroot()))}" for file in sorted(SOURCE.glob("ic_*.xml"))]
TARGET.write_text("\n".join(lines) + "\n")
print(len(lines), "icons")
