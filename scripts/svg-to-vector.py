#!/usr/bin/env python3
"""Convert the group's mascots (brand/grupo/*.svg) into Android VectorDrawables.

Standard library only. The mascots are brands, outside the MIT licence: this script only
translates the shapes; it never relicenses them. Run from the repo root:

  python3 scripts/svg-to-vector.py            # write ui-kit/src/main/res/drawable/mascot_*.xml
  python3 scripts/svg-to-vector.py --check    # fail if a generated drawable is stale
"""
from __future__ import annotations

import argparse
import math
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SVG_DIR = ROOT / "brand" / "grupo"
OUT_DIR = ROOT / "ui-kit" / "src" / "main" / "res" / "drawable"
NS = "{http://www.w3.org/2000/svg}"

NAMED = {"white": "#ffffff", "black": "#000000", "none": None}


def colour(value: str | None, opacity: float = 1.0) -> str | None:
    if value is None:
        return None
    value = value.strip()
    if value in NAMED:
        value = NAMED[value]
        if value is None:
            return None
    m = re.fullmatch(r"#([0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})", value)
    if not m:
        return "#000000"
    hexv = m.group(1)
    if len(hexv) == 3:
        hexv = "".join(c * 2 for c in hexv)
    if len(hexv) == 6:
        rrggbb, aa = hexv.upper(), 1.0
    else:
        # Input #RRGGBBAA; Android wants #AARRGGBB.
        rrggbb, aa = hexv[:6].upper(), int(hexv[6:8], 16) / 255
    alpha = round(max(0.0, min(1.0, aa * opacity)) * 255)
    return f"#{alpha:02X}{rrggbb}"


def num(v, default=0.0):
    if v is None:
        return default
    return float(str(v).replace("px", "").strip())


def fmt(v: float) -> str:
    s = f"{v:.3f}".rstrip("0").rstrip(".")
    return s if s not in ("", "-0") else "0"


def rect_path(x, y, w, h, rx, ry):
    rx = min(rx, w / 2)
    ry = min(ry if ry else rx, h / 2)
    if rx <= 0:
        return f"M{fmt(x)},{fmt(y)} H{fmt(x + w)} V{fmt(y + h)} H{fmt(x)} Z"
    return (
        f"M{fmt(x + rx)},{fmt(y)} H{fmt(x + w - rx)} A{fmt(rx)},{fmt(ry)} 0 0 1 {fmt(x + w)},{fmt(y + ry)} "
        f"V{fmt(y + h - ry)} A{fmt(rx)},{fmt(ry)} 0 0 1 {fmt(x + w - rx)},{fmt(y + h)} "
        f"H{fmt(x + rx)} A{fmt(rx)},{fmt(ry)} 0 0 1 {fmt(x)},{fmt(y + h - ry)} "
        f"V{fmt(y + ry)} A{fmt(rx)},{fmt(ry)} 0 0 1 {fmt(x + rx)},{fmt(y)} Z"
    )


def ellipse_path(cx, cy, rx, ry):
    return (
        f"M{fmt(cx - rx)},{fmt(cy)} A{fmt(rx)},{fmt(ry)} 0 1 0 {fmt(cx + rx)},{fmt(cy)} "
        f"A{fmt(rx)},{fmt(ry)} 0 1 0 {fmt(cx - rx)},{fmt(cy)} Z"
    )


def path_bbox(d: str):
    """Rough bounding box of a path from its coordinate pairs (good enough for gradients)."""
    tokens = re.findall(r"-?\d*\.?\d+(?:e-?\d+)?", d)
    nums = [float(t) for t in tokens]
    xs, ys = nums[0::2], nums[1::2]
    if not xs or not ys:
        return None
    return min(xs), min(ys), max(xs), max(ys)


def shape_bbox(el, tag, path_data):
    if tag == "rect":
        x, y, w, h = num(el.get("x")), num(el.get("y")), num(el.get("width")), num(el.get("height"))
        return x, y, x + w, y + h
    if tag == "circle":
        cx, cy, r = num(el.get("cx")), num(el.get("cy")), num(el.get("r"))
        return cx - r, cy - r, cx + r, cy + r
    if tag == "ellipse":
        cx, cy, rx, ry = num(el.get("cx")), num(el.get("cy")), num(el.get("rx")), num(el.get("ry"))
        return cx - rx, cy - ry, cx + rx, cy + ry
    if tag == "line":
        x1, y1, x2, y2 = num(el.get("x1")), num(el.get("y1")), num(el.get("x2")), num(el.get("y2"))
        return min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2)
    if tag == "polygon":
        pts = [float(v) for v in re.findall(r"-?\d*\.?\d+", el.get("points", ""))]
        xs, ys = pts[0::2], pts[1::2]
        return (min(xs), min(ys), max(xs), max(ys)) if xs and ys else None
    if tag == "path" and path_data:
        return path_bbox(path_data)
    return None


def parse_gradients(root):
    grads = {}
    for g in root.iter():
        tag = g.tag.replace(NS, "")
        if tag != "linearGradient":
            continue
        gid = g.get("id")
        stops = []
        for s in g:
            if s.tag.replace(NS, "") == "stop":
                stops.append((num(s.get("offset")), s.get("stop-color", "#000"), num(s.get("stop-opacity"), 1.0)))
        grads[gid] = {
            "x1": num(g.get("x1"), 0.0), "y1": num(g.get("y1"), 0.0),
            "x2": num(g.get("x2"), 1.0), "y2": num(g.get("y2"), 0.0),
            "userSpace": g.get("gradientUnits") == "userSpaceOnUse",
            "stops": stops,
        }
    return grads


def gradient_xml(grad, bbox):
    if grad["userSpace"] or not bbox:
        x0, y0, x1, y1 = grad["x1"], grad["y1"], grad["x2"], grad["y2"]
    else:
        bx0, by0, bx1, by1 = bbox
        bw, bh = bx1 - bx0, by1 - by0
        x0, y0 = bx0 + grad["x1"] * bw, by0 + grad["y1"] * bh
        x1, y1 = bx0 + grad["x2"] * bw, by0 + grad["y2"] * bh
    stops = grad["stops"] or [(0.0, "#000", 1.0), (1.0, "#000", 1.0)]
    start = colour(stops[0][1], stops[0][2])
    end = colour(stops[-1][1], stops[-1][2])
    attrs = (
        f'android:type="linear" android:startX="{fmt(x0)}" android:startY="{fmt(y0)}" '
        f'android:endX="{fmt(x1)}" android:endY="{fmt(y1)}" android:startColor="{start}" android:endColor="{end}"'
    )
    if len(stops) > 2:
        # With child <item>s Android ignores startColor/endColor: every stop, ends included, must be an item.
        items = "".join(f'<item android:offset="{fmt(o)}" android:color="{colour(c, a)}"/>' for o, c, a in stops)
        base = (
            f'android:type="linear" android:startX="{fmt(x0)}" android:startY="{fmt(y0)}" '
            f'android:endX="{fmt(x1)}" android:endY="{fmt(y1)}"'
        )
        return f"<gradient {base}>{items}</gradient>"
    return f"<gradient {attrs}/>"


def convert_element(el, grads, indent="    "):
    tag = el.tag.replace(NS, "")
    if tag in ("defs", "title", "style", "desc", "metadata"):
        return ""
    if tag == "g":
        attrs = []
        transform = el.get("transform", "")
        m = re.search(r"rotate\(\s*(-?[\d.]+)(?:[\s,]+(-?[\d.]+)[\s,]+(-?[\d.]+))?\s*\)", transform)
        if m:
            attrs.append(f'android:rotation="{fmt(float(m.group(1)))}"')
            if m.group(2) is not None:
                attrs.append(f'android:pivotX="{fmt(float(m.group(2)))}"')
                attrs.append(f'android:pivotY="{fmt(float(m.group(3)))}"')
        m = re.search(r"translate\(\s*(-?[\d.]+)(?:[\s,]+(-?[\d.]+))?\s*\)", transform)
        if m:
            # VectorDrawable groups use translateX/translateY (not the View property translationX/Y).
            attrs.append(f'android:translateX="{fmt(float(m.group(1)))}"')
            attrs.append(f'android:translateY="{fmt(float(m.group(2) or 0))}"')
        m = re.search(r"scale\(\s*(-?[\d.]+)(?:[\s,]+(-?[\d.]+))?\s*\)", transform)
        if m:
            attrs.append(f'android:scaleX="{fmt(float(m.group(1)))}"')
            attrs.append(f'android:scaleY="{fmt(float(m.group(2) or m.group(1)))}"')
        inner = "".join(convert_element(child, grads, indent + "    ") for child in el)
        if not inner:
            return ""
        attr = (" " + " ".join(attrs)) if attrs else ""
        return f"{indent}<group{attr}>\n{inner}{indent}</group>\n"

    if tag not in ("path", "rect", "circle", "ellipse", "line", "polygon"):
        return ""
    if tag == "path":
        d = el.get("d", "")
    elif tag == "rect":
        x, y, w, h = num(el.get("x")), num(el.get("y")), num(el.get("width")), num(el.get("height"))
        rx = num(el.get("rx"), num(el.get("ry"), 0.0))
        ry = num(el.get("ry"), rx)
        d = rect_path(x, y, w, h, rx, ry)
    elif tag == "circle":
        d = ellipse_path(num(el.get("cx")), num(el.get("cy")), num(el.get("r")), num(el.get("r")))
    elif tag == "ellipse":
        d = ellipse_path(num(el.get("cx")), num(el.get("cy")), num(el.get("rx")), num(el.get("ry")))
    elif tag == "line":
        d = f"M{fmt(num(el.get('x1')))},{fmt(num(el.get('y1')))} L{fmt(num(el.get('x2')))},{fmt(num(el.get('y2')))}"
    else:  # polygon
        pts = [float(v) for v in re.findall(r"-?\d*\.?\d+", el.get("points", ""))]
        pairs = [f"{fmt(pts[i])},{fmt(pts[i + 1])}" for i in range(0, len(pts) - 1, 2)]
        if not pairs:
            return ""
        d = "M" + " L".join(pairs) + " Z"

    opacity = num(el.get("opacity"), 1.0)
    fill = el.get("fill")
    stroke = el.get("stroke")
    attrs = [f'android:pathData="{d}"']
    inner = ""
    if fill and fill.startswith("url(#"):
        gid = fill[5:-1]
        grad = grads.get(gid)
        if grad:
            bbox = shape_bbox(el, tag, d if tag == "path" else None)
            inner = f'{indent}    <aapt:attr name="android:fillColor">{gradient_xml(grad, bbox)}</aapt:attr>\n'
    elif fill != "none" and fill is not None:
        c = colour(fill, opacity * num(el.get("fill-opacity"), 1.0))
        if c:
            attrs.append(f'android:fillColor="{c}"')
    if stroke and stroke != "none":
        c = colour(stroke, opacity * num(el.get("stroke-opacity"), 1.0))
        if c:
            attrs.append(f'android:strokeColor="{c}"')
        attrs.append(f'android:strokeWidth="{fmt(num(el.get("stroke-width"), 1.0))}"')
        cap = {"round": "round", "square": "square"}.get(el.get("stroke-linecap"), "butt")
        attrs.append(f'android:strokeLineCap="{cap}"')
        join = {"round": "round", "bevel": "bevel"}.get(el.get("stroke-linejoin"), "miter")
        attrs.append(f'android:strokeLineJoin="{join}"')
    elif fill is None and stroke is None:
        return ""
    if el.get("fill-rule") == "evenodd":
        attrs.append('android:fillType="evenOdd"')

    if inner:
        # Gradient fills cannot live on the same <path> as other attributes: keep the path and nest the attr.
        return f'{indent}<path {" ".join(attrs)}>\n{inner}{indent}</path>\n'
    return f'{indent}<path {" ".join(attrs)}/>\n'


def convert(svg_path: Path) -> str:
    text = svg_path.read_text(encoding="utf-8")
    root = ET.fromstring(text)
    vb = [float(v) for v in re.split(r"[\s,]+", root.get("viewBox", "0 0 260 300").strip())]
    minx, miny, vw, vh = vb
    grads = parse_gradients(root)
    body = []
    for child in root:
        tag = child.tag.replace(NS, "")
        if tag in ("defs", "title", "style"):
            continue
        body.append(convert_element(child, grads, "  "))
    height_dp = round(64 * vh / vw)
    group = f'  <group android:translateX="{fmt(-minx)}" android:translateY="{fmt(-miny)}">\n' + "".join(
        line for line in body if line
    ).replace("  ", "    ").rstrip("\n") + "\n  </group>\n"
    return (
        f'<?xml version="1.0" encoding="utf-8"?>\n'
        f'<!-- Generated by scripts/svg-to-vector.py from brand/grupo/{svg_path.name}. Brand mascot: outside the MIT licence. -->\n'
        f'<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        f'    xmlns:aapt="http://schemas.android.com/aapt"\n'
        f'    android:width="64dp"\n'
        f'    android:height="{height_dp}dp"\n'
        f'    android:viewportWidth="{fmt(vw)}"\n'
        f'    android:viewportHeight="{fmt(vh)}">\n'
        f'{group}'
        f'</vector>\n'
    )


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--check", action="store_true")
    args = ap.parse_args(argv)
    if not SVG_DIR.is_dir():
        raise SystemExit(f"missing {SVG_DIR} (is the brand/ submodule checked out?)")
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    stale = False
    for svg in sorted(SVG_DIR.glob("*.svg")):
        xml = convert(svg)
        out = OUT_DIR / f"mascot_{svg.stem}.xml"
        if args.check:
            if not out.is_file() or out.read_text(encoding="utf-8") != xml:
                print(f"stale: {out.relative_to(ROOT)}", file=sys.stderr)
                stale = True
        else:
            out.write_text(xml, encoding="utf-8")
            print(f"wrote {out.relative_to(ROOT)}")
    return 1 if stale else 0


if __name__ == "__main__":
    sys.exit(main())
