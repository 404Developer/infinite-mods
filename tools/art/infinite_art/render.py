"""Renders a model to an inventory icon: a small software rasterizer with a depth buffer."""

from __future__ import annotations

import math

import numpy as np
from PIL import Image

from .model import Model

NORMAL_LIGHT = np.array([-0.45, 0.85, 0.35])
NORMAL_LIGHT = NORMAL_LIGHT / np.linalg.norm(NORMAL_LIGHT)


def _camera(yaw: float, pitch: float) -> np.ndarray:
    """World to view: turn by yaw about Y, then tip by pitch about X. The viewer looks down -Z."""
    y, p = math.radians(yaw), math.radians(pitch)
    ry = np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
    rx = np.array([[1, 0, 0], [0, math.cos(p), -math.sin(p)], [0, math.sin(p), math.cos(p)]])
    return rx @ ry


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
    tex = model.texture
    th, tw = tex.shape[:2]
    view = _camera(yaw, pitch)
    if model_rotation is not None:
        view = view @ model_rotation
    res = size * supersample

    # Centre the model on its bounding box, in view space.
    faces = []
    all_pts = []
    for p in model.placed:
        pts = (p.corners - np.array([0, 16, 0])) @ view.T
        world_normal = np.cross(p.corners[1] - p.corners[0], p.corners[3] - p.corners[0])
        n = np.linalg.norm(world_normal)
        if n == 0:
            continue
        world_normal /= n
        if model_rotation is not None:
            world_normal = model_rotation @ world_normal
        faces.append((p, pts, world_normal))
        all_pts.append(pts)
    allp = np.concatenate(all_pts)
    lo, hi = allp.min(axis=0), allp.max(axis=0)
    span = max(hi[0] - lo[0], hi[1] - lo[1])
    scale = res * (1 - 2 * margin) / span
    cx, cy = (lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2

    color = np.zeros((res, res, 3))
    alpha = np.zeros((res, res))
    depth = np.full((res, res), -np.inf)

    for p, pts, normal in faces:
        # Screen space: x right, y down; larger z is nearer the viewer.
        sx = (pts[:, 0] - cx) * scale + res / 2
        sy = (cy - pts[:, 1]) * scale + res / 2
        sz = pts[:, 2]
        # Cull faces turned away: their corners wind the other way on screen.
        area = (sx[1] - sx[0]) * (sy[3] - sy[0]) - (sx[3] - sx[0]) * (sy[1] - sy[0])
        if area <= 0 and not p.box.double_sided:
            continue
        light = 0.58 + 0.42 * max(0.0, float(np.dot(normal, NORMAL_LIGHT)))
        if normal[1] < -0.5:
            light *= 0.75
        uv = np.array([[p.x, p.y], [p.x + p.w, p.y], [p.x + p.w, p.y + p.h], [p.x, p.y + p.h]], dtype=float)
        for tri in ((0, 1, 2), (0, 2, 3)):
            _raster(tri, sx, sy, sz, uv, tex, tw, th, light, color, alpha, depth)

    img = np.dstack([color, alpha])
    pil = Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8), "RGBA")
    # Premultiply before shrinking so edges don't pick up black.
    arr = np.asarray(pil).astype(float) / 255
    arr[..., :3] *= arr[..., 3:4]
    small = np.asarray(
        Image.fromarray((arr * 255).astype(np.uint8), "RGBA").resize((size, size), Image.BOX)
    ).astype(float) / 255
    a = small[..., 3:4]
    small[..., :3] = np.where(a > 0, small[..., :3] / np.maximum(a, 1e-6), 0)
    return _outline(small, strength=0.0)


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


def _outline(img: np.ndarray, strength: float = 0.6) -> np.ndarray:
    """A soft dark rim just outside the silhouette, so icons read on any background."""
    a = img[..., 3]
    grown = a.copy()
    for dy, dx in ((0, 1), (0, -1), (1, 0), (-1, 0)):
        grown = np.maximum(grown, np.roll(np.roll(a, dy, axis=0), dx, axis=1))
    dark = np.array([0.08, 0.07, 0.06])
    out = img.copy()
    # Partly covered edge pixels lean toward the rim colour instead of keeping stray bright values.
    out[..., :3] = out[..., :3] * a[..., None] + dark * (1 - a[..., None])
    out[..., 3] = np.maximum(a, grown * strength) if strength > 0 else a
    return out
