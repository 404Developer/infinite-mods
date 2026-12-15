"""White silhouette glyphs for creative-library category tabs (the game tints them)."""

from __future__ import annotations

import math

import numpy as np
from PIL import Image, ImageDraw

SIZE = 48
SCALE = 8


def _canvas():
    img = Image.new("L", (SIZE * SCALE, SIZE * SCALE), 0)
    return img, ImageDraw.Draw(img)


def _finish(img: Image.Image) -> np.ndarray:
    small = img.resize((SIZE, SIZE), Image.LANCZOS)
    a = np.asarray(small).astype(float) / 255
    out = np.ones((SIZE, SIZE, 4))
    out[..., 3] = a
    return out


def _s(v: float) -> float:
    return v * SCALE


def building() -> np.ndarray:
    img, d = _canvas()
    for row in range(3):
        left = 5
        for right in ((13, 33, 43) if row == 1 else (23, 43)):
            top = 8 + 11 * row
            d.rounded_rectangle((_s(left), _s(top), _s(right), _s(top + 9)), radius=_s(1), fill=255)
            left = right + 2
    return _finish(img)


def infinity() -> np.ndarray:
    img, d = _canvas()
    w = _s(5.5)
    for cx in (15, 33):
        d.ellipse([_s(cx - 10), _s(14), _s(cx + 10), _s(34)], outline=255, width=int(w))
    return _finish(img)


def gear(teeth: int = 8) -> np.ndarray:
    img, d = _canvas()
    c = _s(24)
    r_out, r_in = _s(21), _s(15)
    pts = []
    for i in range(teeth * 4):
        a = 2 * math.pi * i / (teeth * 4)
        r = r_out if (i % 4) in (1, 2) else r_in
        pts.append((c + r * math.cos(a), c + r * math.sin(a)))
    d.polygon(pts, fill=255)
    d.ellipse([c - _s(6), c - _s(6), c + _s(6), c + _s(6)], fill=0)
    return _finish(img)


def bolt() -> np.ndarray:
    img, d = _canvas()
    pts = [(27, 3), (10, 27), (22, 27), (18, 45), (38, 18), (26, 18), (31, 3)]
    d.polygon([(_s(x), _s(y)) for x, y in pts], fill=255)
    return _finish(img)


def pulse() -> np.ndarray:
    img, d = _canvas()
    points = [(3, 28), (12, 28), (12, 11), (28, 11), (28, 36), (38, 36), (38, 23), (45, 23)]
    d.line([(_s(x), _s(y)) for x, y in points], fill=255, width=int(_s(5)), joint="curve")
    return _finish(img)


def press() -> np.ndarray:
    img, d = _canvas()
    d.rectangle([_s(8), _s(4), _s(40), _s(14)], fill=255)
    d.rectangle([_s(21), _s(14), _s(27), _s(28)], fill=255)
    d.rectangle([_s(12), _s(28), _s(36), _s(33)], fill=255)
    d.rectangle([_s(6), _s(38), _s(42), _s(44)], fill=255)
    return _finish(img)


def crate() -> np.ndarray:
    img, d = _canvas()
    d.rectangle([_s(6), _s(12), _s(42), _s(42)], outline=255, width=int(_s(4.5)))
    d.line([_s(6), _s(12), _s(42), _s(42)], fill=255, width=int(_s(4)))
    d.polygon([(_s(18), _s(2)), (_s(30), _s(2)), (_s(30), _s(8)), (_s(36), _s(8)), (_s(24), _s(14)), (_s(12), _s(8)), (_s(18), _s(8))], fill=255)
    return _finish(img)


def ingot() -> np.ndarray:
    img, d = _canvas()
    d.polygon([(_s(4), _s(36)), (_s(12), _s(20)), (_s(36), _s(20)), (_s(44), _s(36))], fill=255)
    d.polygon([(_s(12), _s(20)), (_s(16), _s(12)), (_s(32), _s(12)), (_s(36), _s(20))], fill=200)
    return _finish(img)


def probe() -> np.ndarray:
    img, d = _canvas()
    d.ellipse([_s(16), _s(4), _s(42), _s(30)], outline=255, width=int(_s(5)))
    d.line([_s(19), _s(27), _s(5), _s(43)], fill=255, width=int(_s(7)))
    d.ellipse([_s(25), _s(13), _s(33), _s(21)], fill=255)
    return _finish(img)
