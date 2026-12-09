"""Procedural painting in a soft, hand-painted pixel style.

Every function works on float RGBA arrays shaped (height, width, 4) with values from 0 to 1, so
layers can be mixed freely and only rounded to 8 bits when saved.
"""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np


def rgb(hex_color: str) -> np.ndarray:
    """'#a1b2c3' as an array of three floats."""
    h = hex_color.lstrip("#")
    return np.array([int(h[i : i + 2], 16) / 255.0 for i in (0, 2, 4)])


def canvas(w: int, h: int, color: str | np.ndarray = "#000000", alpha: float = 1.0) -> np.ndarray:
    img = np.zeros((h, w, 4))
    img[..., :3] = rgb(color) if isinstance(color, str) else color
    img[..., 3] = alpha
    return img


def value_noise(w: int, h: int, cell_x: float, cell_y: float, seed: int) -> np.ndarray:
    """Smooth noise from 0 to 1: random values on a grid, blended with a smoothstep."""
    r = np.random.default_rng(seed)
    gw = int(np.ceil(w / cell_x)) + 2
    gh = int(np.ceil(h / cell_y)) + 2
    grid = r.random((gh, gw))
    xs = np.arange(w) / cell_x + r.random()
    ys = np.arange(h) / cell_y + r.random()
    x0 = np.floor(xs).astype(int)
    y0 = np.floor(ys).astype(int)
    fx = xs - x0
    fy = ys - y0
    fx = fx * fx * (3 - 2 * fx)
    fy = fy * fy * (3 - 2 * fy)
    a = grid[y0[:, None], x0[None, :]]
    b = grid[y0[:, None], x0[None, :] + 1]
    c = grid[y0[:, None] + 1, x0[None, :]]
    d = grid[y0[:, None] + 1, x0[None, :] + 1]
    top = a + (b - a) * fx[None, :]
    bottom = c + (d - c) * fx[None, :]
    return top + (bottom - top) * fy[:, None]


def fbm(w: int, h: int, cell: float, seed: int, octaves: int = 3, stretch: float = 1.0) -> np.ndarray:
    """Layered noise from 0 to 1. stretch > 1 drags it out along x (wood grain, brushed metal)."""
    total = np.zeros((h, w))
    weight = 1.0
    norm = 0.0
    for i in range(octaves):
        c = max(cell / (2**i), 0.75)
        total += weight * value_noise(w, h, c * stretch, c, seed + 101 * i)
        norm += weight
        weight *= 0.5
    return total / norm


@dataclass(frozen=True)
class Material:
    """Three tones of a surface and how much it varies."""

    dark: str
    base: str
    light: str
    variation: float = 0.35
    speckle: float = 0.18
    stretch: float = 1.0
    cell: float = 6.0

    def tone(self, t: np.ndarray) -> np.ndarray:
        """Color for each value of t: 0 is the dark tone, 0.5 the base, 1 the light one."""
        t = np.clip(t, 0, 1)[..., None]
        dark, base, light = rgb(self.dark), rgb(self.base), rgb(self.light)
        low = dark + (base - dark) * (t / 0.5)
        high = base + (light - base) * ((t - 0.5) / 0.5)
        return np.where(t < 0.5, low, high)


IRON = Material("#2b2e35", "#4d525c", "#7a808b", variation=0.30, speckle=0.16, stretch=3.0)
STEEL = Material("#3a3f48", "#666d78", "#9aa1ab", variation=0.28, speckle=0.14, stretch=4.0)
BRONZE = Material("#5e3c1b", "#a26d35", "#dcac63", variation=0.40, speckle=0.16, stretch=2.5)
COPPER = Material("#5d2c17", "#a95a32", "#e39563", variation=0.40, speckle=0.18, stretch=2.0)
VERDIGRIS = Material("#22524f", "#3f8c84", "#7cc7bb", variation=0.45, speckle=0.22, cell=4.0)
TIMBER = Material("#3a2617", "#674529", "#8f6640", variation=0.30, speckle=0.12, stretch=6.0, cell=5.0)
CASING = Material("#26282d", "#3b3e45", "#575b63", variation=0.25, speckle=0.14, stretch=1.5)
GLOW = Material("#1aa6c8", "#5fe3ff", "#d9fbff", variation=0.35, speckle=0.10, cell=3.0)
BRASS_DARK = Material("#4a3315", "#7d5a26", "#b98d42", variation=0.35, speckle=0.15, stretch=2.0)


def surface(w: int, h: int, material: Material, seed: int) -> np.ndarray:
    """A base layer of the material with soft blotches and fine speckle."""
    blotch = fbm(w, h, material.cell, seed, octaves=3, stretch=material.stretch)
    speck = value_noise(w, h, 1.0, 1.0, seed + 7)
    t = 0.5 + (blotch - 0.5) * material.variation * 2 + (speck - 0.5) * material.speckle
    img = canvas(w, h)
    img[..., :3] = material.tone(t)
    return img


def shade(img: np.ndarray, amount: float, mask: np.ndarray | None = None) -> np.ndarray:
    """Lightens (amount > 0) or darkens (amount < 0) the image, optionally only where mask is set."""
    out = img.copy()
    if amount >= 0:
        delta = (1 - out[..., :3]) * amount
    else:
        delta = out[..., :3] * amount
    if mask is not None:
        delta = delta * mask[..., None]
    out[..., :3] += delta
    return out


def bevel(img: np.ndarray, light: float = 0.18, dark: float = 0.30, width: int = 1) -> np.ndarray:
    """Lit top and left edges, shadowed bottom and right ones, like a raised plate."""
    h, w = img.shape[:2]
    out = img.copy()
    for i in range(min(width, h // 2, w // 2)):
        fade = 1.0 - i / max(width, 1)
        out[i, i : w - i] = shade(out[i : i + 1, i : w - i], light * fade)[0]
        out[i : h - i, i] = shade(out[i : h - i, i : i + 1], light * fade)[:, 0]
        out[h - 1 - i, i : w - i] = shade(out[h - 1 - i : h - i, i : w - i], -dark * fade)[0]
        out[i : h - i, w - 1 - i] = shade(out[i : h - i, w - 1 - i : w - i], -dark * fade)[:, 0]
    return out


def rim(img: np.ndarray, dark: float = 0.35) -> np.ndarray:
    """A thin dark outline around the whole face, as the seams between painted parts."""
    out = img.copy()
    out[0, :] = shade(out[0:1, :], -dark)[0]
    out[-1, :] = shade(out[-1:, :], -dark)[0]
    out[:, 0] = shade(out[:, 0:1], -dark)[:, 0]
    out[:, -1] = shade(out[:, -1:], -dark)[:, 0]
    return out


def inset(img: np.ndarray, x0: int, y0: int, x1: int, y1: int, depth: float = 0.25, fill: float = -0.08) -> np.ndarray:
    """A recessed panel from (x0, y0) to (x1, y1) inclusive: shadow on top and left, light on bottom and right."""
    out = img.copy()
    out[y0 : y1 + 1, x0 : x1 + 1] = shade(out[y0 : y1 + 1, x0 : x1 + 1], fill)
    out[y0, x0 : x1 + 1] = shade(out[y0 : y0 + 1, x0 : x1 + 1], -depth)[0]
    out[y0 : y1 + 1, x0] = shade(out[y0 : y1 + 1, x0 : x0 + 1], -depth)[:, 0]
    out[y1, x0 : x1 + 1] = shade(out[y1 : y1 + 1, x0 : x1 + 1], depth * 0.6)[0]
    out[y0 : y1 + 1, x1] = shade(out[y0 : y1 + 1, x1 : x1 + 1], depth * 0.6)[:, 0]
    return out


def rivet(img: np.ndarray, x: int, y: int, material: Material = BRONZE) -> np.ndarray:
    """A 2x2 domed rivet with its top-left corner at x, y."""
    out = img.copy()
    h, w = out.shape[:2]
    if not (0 <= x < w - 1 and 0 <= y < h - 1):
        return out
    out[y, x, :3] = rgb(material.light)
    out[y, x + 1, :3] = rgb(material.base)
    out[y + 1, x, :3] = rgb(material.base)
    out[y + 1, x + 1, :3] = rgb(material.dark)
    return out


def rivet_corners(img: np.ndarray, margin: int = 2, material: Material = BRONZE) -> np.ndarray:
    h, w = img.shape[:2]
    out = img
    for x, y in ((margin, margin), (w - margin - 2, margin), (margin, h - margin - 2), (w - margin - 2, h - margin - 2)):
        out = rivet(out, x, y, material)
    return out


def patina(img: np.ndarray, seed: int, coverage: float = 0.35, material: Material = VERDIGRIS) -> np.ndarray:
    """Blotches of verdigris creeping over metal, thickest along the edges."""
    h, w = img.shape[:2]
    n = fbm(w, h, 3.0, seed, octaves=3)
    yy, xx = np.mgrid[0:h, 0:w]
    edge = np.minimum.reduce([xx, yy, w - 1 - xx, h - 1 - yy]).astype(float)
    edge = np.clip(1 - edge / max(2.0, min(w, h) * 0.35), 0, 1)
    mask = np.clip((n + edge * 0.35 - (1 - coverage)) * 6, 0, 1)
    layer = surface(w, h, material, seed + 3)
    out = img.copy()
    out[..., :3] = out[..., :3] * (1 - mask[..., None]) + layer[..., :3] * mask[..., None]
    return out


def bands(img: np.ndarray, rows: list[int], material: Material, seed: int, height: int = 1) -> np.ndarray:
    """Horizontal straps of another material at the given rows."""
    h, w = img.shape[:2]
    out = img.copy()
    strap = bevel(surface(w, h, material, seed), 0.15, 0.25)
    for r in rows:
        for i in range(height):
            if 0 <= r + i < h:
                out[r + i] = strap[r + i]
        if 0 <= r - 1 < h:
            out[r - 1] = shade(out[r - 1 : r], -0.25)[0]
        if 0 <= r + height < h:
            out[r + height] = shade(out[r + height : r + height + 1], -0.15)[0]
    return out


def glow_slots(img: np.ndarray, rects: list[tuple[int, int, int, int]], seed: int) -> np.ndarray:
    """Openings showing a bright cyan core: rectangles (x0, y0, x1, y1) inclusive."""
    out = img.copy()
    for k, (x0, y0, x1, y1) in enumerate(rects):
        w, h = x1 - x0 + 1, y1 - y0 + 1
        core = surface(w, h, GLOW, seed + k)
        yy = np.linspace(0, 1, h)[:, None, None]
        core[..., :3] = core[..., :3] * (0.75 + 0.35 * (1 - np.abs(yy - 0.5) * 2))
        out[y0 : y1 + 1, x0 : x1 + 1] = core
        out = inset(out, x0 - 1, y0 - 1, x1 + 1, y1 + 1, depth=0.35, fill=0.0) if x0 > 0 and y0 > 0 else out
    return out


def wood_planks(w: int, h: int, seed: int, plank: int = 8, vertical: bool = False) -> np.ndarray:
    """Timber boards with grain and dark gaps between them."""
    if vertical:
        return np.transpose(wood_planks(h, w, seed, plank, False), (1, 0, 2))
    img = surface(w, h, TIMBER, seed)
    grain = fbm(w, h, 2.0, seed + 11, octaves=2, stretch=6.0)
    img = shade(img, -0.18, np.clip((grain - 0.55) * 4, 0, 1))
    for y in range(plank, h, plank):
        img[y - 1] = shade(img[y - 1 : y], -0.45)[0]
        img[y] = shade(img[y : y + 1], 0.10)[0]
    return img


def finish(img: np.ndarray) -> np.ndarray:
    return np.clip(img, 0, 1)
