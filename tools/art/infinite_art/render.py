"""Renders a model: inventory icons, and previews for reviewing art.

A small software rasterizer with a depth buffer. Geometry edges are smoothed by rendering several
samples a pixel; textures are sampled nearest, so each texel stays a hard-edged square.

The key light comes from the upper left of the picture, whichever way the model is turned: top
faces are brightest, faces turned to the left a little darker, faces turned to the right darkest.
"""

from __future__ import annotations

import math

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

from .model import Model

# In view space: x right, y up, z toward the viewer.
VIEW_LIGHT = np.array([-0.6, 0.66, 0.45])
VIEW_LIGHT = VIEW_LIGHT / np.linalg.norm(VIEW_LIGHT)
AMBIENT, DIFFUSE = 0.76, 0.30


def _camera(yaw: float, pitch: float) -> np.ndarray:
    """World to view: turn by yaw about Y, then tip by pitch about X. The viewer looks down -Z."""
    y, p = math.radians(yaw), math.radians(pitch)
    ry = np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
    rx = np.array([[1, 0, 0], [0, math.cos(p), -math.sin(p)], [0, math.sin(p), math.cos(p)]])
    return rx @ ry


def _faces(model: Model, view: np.ndarray):
    out = []
    for p in model.placed:
        pts = (p.corners - np.array([0, 16, 0])) @ view.T
        # Corners run top left, top right, bottom right, bottom left seen from outside: down x right
        # points out of the face.
        normal = np.cross(pts[3] - pts[0], pts[1] - pts[0])
        n = np.linalg.norm(normal)
        if n == 0:
            continue
        out.append((p, pts, normal / n))
    return out


def _light(normal_view: np.ndarray) -> float:
    lit = AMBIENT + DIFFUSE * max(0.0, float(np.dot(normal_view, VIEW_LIGHT)))
    return min(1.0, lit)


def _draw(model: Model, view: np.ndarray, res: int, margin: float, extra: np.ndarray | None = None):
    """Rasterizes the model at res x res: colour, coverage, and how world points map to the screen."""
    tex = model.texture
    th, tw = tex.shape[:2]
    faces = _faces(model, view)
    allp = np.concatenate([f[1] for f in faces] + ([(extra - np.array([0, 16, 0])) @ view.T] if extra is not None else []))
    lo, hi = allp.min(axis=0), allp.max(axis=0)
    span = max(hi[0] - lo[0], hi[1] - lo[1])
    scale = res * (1 - 2 * margin) / span
    cx, cy = (lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2

    def to_screen(pts):
        return (pts[:, 0] - cx) * scale + res / 2, (cy - pts[:, 1]) * scale + res / 2

    color = np.zeros((res, res, 3))
    alpha = np.zeros((res, res))
    depth = np.full((res, res), -np.inf)
    for p, pts, normal in faces:
        sx, sy = to_screen(pts)
        sz = pts[:, 2]
        # Cull faces turned away: their corners wind the other way on screen.
        area = (sx[1] - sx[0]) * (sy[3] - sy[0]) - (sx[3] - sx[0]) * (sy[1] - sy[0])
        if area <= 0 and not p.box.double_sided:
            continue
        light = 1.0 if p.box.shading == "fullbright" else _light(normal)
        uv = np.array([[p.x, p.y], [p.x + p.w, p.y], [p.x + p.w, p.y + p.h], [p.x, p.y + p.h]], dtype=float)
        for tri in ((0, 1, 2), (0, 2, 3)):
            _raster(tri, sx, sy, sz, uv, tex, tw, th, light, color, alpha, depth)
    return color, alpha, lambda world: to_screen((world - np.array([0, 16, 0])) @ view.T)


def _shrink(color: np.ndarray, alpha: np.ndarray, size: int) -> np.ndarray:
    """Premultiplied box filter down to size x size: smooth edges, no dark fringes."""
    img = np.dstack([color * alpha[..., None], alpha])
    pil = Image.fromarray((np.clip(img, 0, 1) * 255 + 0.5).astype(np.uint8), "RGBA")
    small = np.asarray(pil.resize((size, size), Image.BOX)).astype(float) / 255
    a = small[..., 3:4]
    small[..., :3] = np.where(a > 0, small[..., :3] / np.maximum(a, 1e-6), 0)
    return small


def render_icon(
    model: Model,
    size: int = 64,
    supersample: int = 4,
    yaw: float = -45.0,
    pitch: float = 30.0,
    margin: float = 0.08,
    model_rotation: np.ndarray | None = None,
) -> np.ndarray:
    """The model seen from above at a three-quarter angle, as float RGBA (size x size)."""
    assert model.texture is not None, "pack() the model first"
    view = _camera(yaw, pitch)
    if model_rotation is not None:
        view = view @ model_rotation
    color, alpha, _ = _draw(model, view, size * supersample, margin)
    return _shrink(color, alpha, size)


def render_preview(
    model: Model,
    size: int = 512,
    yaw: float = -40.0,
    pitch: float = 30.0,
    margin: float = 0.1,
    background: str = "#f2e9d6",
    shadow: float = 0.38,
    supersample: int = 3,
    model_rotation: np.ndarray | None = None,
) -> Image.Image:
    """The model at a three-quarter view from above on a plain ground, with a soft contact shadow
    under it: for comparing with the style guides."""
    assert model.texture is not None, "pack() the model first"
    view = _camera(yaw, pitch)
    if model_rotation is not None:
        view = view @ model_rotation
    res = size * supersample
    # The ground lies under the model as it is shown (turned by model_rotation about the block's
    # centre); the shadow's outline is worked out there, then turned back into model space.
    turn = np.eye(3) if model_rotation is None else model_rotation
    centre = np.array([0, 16, 0])
    shown = (np.concatenate([p.corners for p in model.placed]) - centre) @ turn.T + centre
    lo, hi = shown.min(axis=0), shown.max(axis=0)
    ground = lo[1] - 0.05
    pad = 2.5
    ring = np.array(
        [
            [(lo[0] + hi[0]) / 2 + ((hi[0] - lo[0]) / 2 + pad) * math.cos(a), ground, (lo[2] + hi[2]) / 2 + ((hi[2] - lo[2]) / 2 + pad) * math.sin(a)]
            for a in np.linspace(0, 2 * math.pi, 48, endpoint=False)
        ]
    )
    ring = (ring - centre) @ turn + centre
    color, alpha, to_screen = _draw(model, view, res, margin, extra=ring)
    bg = np.array(Image.new("RGB", (1, 1), background)).astype(float)[0, 0] / 255
    out = np.ones((res, res, 3)) * bg
    if shadow > 0:
        sx, sy = to_screen(ring)
        mask = Image.new("L", (res, res), 0)
        ImageDraw.Draw(mask).polygon(list(zip(sx, sy)), fill=255)
        mask = mask.filter(ImageFilter.GaussianBlur(res / 45))
        m = np.asarray(mask).astype(float)[..., None] / 255
        out = out * (1 - shadow * m)
    out = out * (1 - alpha[..., None]) + color * alpha[..., None]
    img = Image.fromarray((np.clip(out, 0, 1) * 255 + 0.5).astype(np.uint8), "RGB")
    return img.resize((size, size), Image.BOX)


def _raster(tri, sx, sy, sz, uv, tex, tw, th, light, color, alpha, depth):
    i, j, k = tri
    x0, y0, x1, y1, x2, y2 = sx[i], sy[i], sx[j], sy[j], sx[k], sy[k]
    minx = max(int(math.floor(min(x0, x1, x2))), 0)
    maxx = min(int(math.ceil(max(x0, x1, x2))), color.shape[1] - 1)
    miny = max(int(math.floor(min(y0, y1, y2))), 0)
    maxy = min(int(math.ceil(max(y0, y1, y2))), color.shape[0] - 1)
    if minx > maxx or miny > maxy:
        return
    denom = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2)
    if abs(denom) < 1e-9:
        return
    ys, xs = np.mgrid[miny : maxy + 1, minx : maxx + 1]
    px, py = xs + 0.5, ys + 0.5
    w0 = ((y1 - y2) * (px - x2) + (x2 - x1) * (py - y2)) / denom
    w1 = ((y2 - y0) * (px - x2) + (x0 - x2) * (py - y2)) / denom
    w2 = 1 - w0 - w1
    inside = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
    if not inside.any():
        return
    z = w0 * sz[i] + w1 * sz[j] + w2 * sz[k]
    region = depth[miny : maxy + 1, minx : maxx + 1]
    nearer = inside & (z > region + 1e-6)
    if not nearer.any():
        return
    u = w0 * uv[i, 0] + w1 * uv[j, 0] + w2 * uv[k, 0]
    v = w0 * uv[i, 1] + w1 * uv[j, 1] + w2 * uv[k, 1]
    tu = np.clip(np.floor(u).astype(int), 0, tw - 1)
    tv = np.clip(np.floor(v).astype(int), 0, th - 1)
    texel = tex[tv, tu]
    opaque = nearer & (texel[..., 3] > 0.5)
    if not opaque.any():
        return
    region[opaque] = z[opaque]
    color[miny : maxy + 1, minx : maxx + 1][opaque] = texel[..., :3][opaque] * light
    alpha[miny : maxy + 1, minx : maxx + 1][opaque] = 1.0
