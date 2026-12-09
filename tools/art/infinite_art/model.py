"""Block and item models in Hytale's .blockymodel format, built from boxes.

Coordinates are model units: 32 to a block, x and z centred on the block, y from its floor. Each
box face is painted by a function and packed into one texture at one texel per unit.

Face names follow the format: front is +Z, back -Z, left +X, right -X, top +Y, bottom -Y.
"""

from __future__ import annotations

import json
import math
from dataclasses import dataclass, field
from pathlib import Path
from typing import Callable

import numpy as np
from PIL import Image

from . import paint

FACES = ("front", "back", "left", "right", "top", "bottom")
SIDES = ("front", "back", "left", "right")

Painter = Callable[[str, int, int], np.ndarray]
Quat = tuple[float, float, float, float]

IDENTITY: Quat = (0.0, 0.0, 0.0, 1.0)


def quat(axis: str, degrees: float) -> Quat:
    """A rotation about one axis, counterclockwise looking down that axis toward the origin."""
    half = math.radians(degrees) / 2
    s, c = math.sin(half), math.cos(half)
    x, y, z = {"x": (s, 0, 0), "y": (0, s, 0), "z": (0, 0, s)}[axis]
    return (round(x, 6), round(y, 6), round(z, 6), round(c, 6))


def qmul(a: Quat, b: Quat) -> Quat:
    ax, ay, az, aw = a
    bx, by, bz, bw = b
    return (
        aw * bx + ax * bw + ay * bz - az * by,
        aw * by - ax * bz + ay * bw + az * bx,
        aw * bz + ax * by - ay * bx + az * bw,
        aw * bw - ax * bx - ay * by - az * bz,
    )


def qmatrix(q: Quat) -> np.ndarray:
    x, y, z, w = q
    return np.array(
        [
            [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
            [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
            [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)],
        ]
    )


def face_size(size: tuple[int, int, int], face: str) -> tuple[int, int]:
    sx, sy, sz = size
    if face in ("front", "back"):
        return sx, sy
    if face in ("left", "right"):
        return sz, sy
    return sx, sz


def face_corners(size: tuple[float, float, float], face: str) -> np.ndarray:
    """The face's corners seen from outside, in texture order: top-left, top-right, bottom-right, bottom-left."""
    hx, hy, hz = (s / 2 for s in size)
    corners = {
        "front": [(-hx, hy, hz), (hx, hy, hz), (hx, -hy, hz), (-hx, -hy, hz)],
        "back": [(hx, hy, -hz), (-hx, hy, -hz), (-hx, -hy, -hz), (hx, -hy, -hz)],
        "left": [(hx, hy, hz), (hx, hy, -hz), (hx, -hy, -hz), (hx, -hy, hz)],
        "right": [(-hx, hy, -hz), (-hx, hy, hz), (-hx, -hy, hz), (-hx, -hy, -hz)],
        "top": [(-hx, hy, -hz), (hx, hy, -hz), (hx, hy, hz), (-hx, hy, hz)],
        "bottom": [(-hx, -hy, hz), (hx, -hy, hz), (hx, -hy, -hz), (-hx, -hy, -hz)],
    }
    return np.array(corners[face], dtype=float)


@dataclass
class Node:
    """A group: a pivot that its children move and turn with."""

    name: str
    pos: tuple[float, float, float] = (0, 0, 0)
    rot: Quat = IDENTITY
    children: list["Node"] = field(default_factory=list)

    def add(self, *nodes: "Node") -> "Node":
        self.children.extend(nodes)
        return self


@dataclass
class Box(Node):
    """A textured box centred on its node's position."""

    size: tuple[int, int, int] = (32, 32, 32)
    paint: Painter | dict[str, Painter] | None = None
    faces: tuple[str, ...] = FACES
    shading: str = "standard"
    double_sided: bool = False

    def painter(self, face: str) -> Painter:
        if callable(self.paint):
            return self.paint
        assert isinstance(self.paint, dict)
        return self.paint.get(face) or self.paint["*"]


@dataclass
class Placed:
    """A box face after packing: where its pixels went and where its corners are in model space."""

    box: Box
    face: str
    x: int
    y: int
    w: int
    h: int
    corners: np.ndarray  # model space, texture order


class Model:
    def __init__(self, nodes: list[Node], fmt: str = "prop"):
        self.nodes = nodes
        self.fmt = fmt
        self.placed: list[Placed] = []
        self.texture: np.ndarray | None = None

    # -- geometry -------------------------------------------------------------------------

    def _walk(self):
        """Yields (node, rotation matrix, origin) in model space for every node."""
        stack = [(n, np.eye(3), np.zeros(3)) for n in reversed(self.nodes)]
        while stack:
            node, parent_m, parent_o = stack.pop()
            origin = parent_o + parent_m @ np.array(node.pos, dtype=float)
            m = parent_m @ qmatrix(node.rot)
            yield node, m, origin
            for child in reversed(node.children):
                stack.append((child, m, origin))

    def bounds(self) -> tuple[np.ndarray, np.ndarray]:
        points = []
        for node, m, origin in self._walk():
            if isinstance(node, Box):
                hx, hy, hz = (s / 2 for s in node.size)
                for sx in (-hx, hx):
                    for sy in (-hy, hy):
                        for sz in (-hz, hz):
                            points.append(origin + m @ np.array([sx, sy, sz]))
        pts = np.array(points)
        return pts.min(axis=0), pts.max(axis=0)

    # -- texture --------------------------------------------------------------------------

    def pack(self, pad: int = 1) -> None:
        """Lays every face out in one texture and paints it."""
        rects = []
        for node, m, origin in self._walk():
            if not isinstance(node, Box):
                continue
            for face in node.faces:
                w, h = face_size(node.size, face)
                if w <= 0 or h <= 0:
                    continue
                corners = np.array([origin + m @ c for c in face_corners(node.size, face)])
                rects.append((node, face, int(w), int(h), corners))
        rects.sort(key=lambda r: (r[3], r[2]), reverse=True)

        area = sum((r[2] + pad) * (r[3] + pad) for r in rects)
        width = 16
        while width * width < area * 1.15 or width < max(r[2] for r in rects) + pad:
            width *= 2
        x = y = shelf = 0
        placed = []
        for node, face, w, h, corners in rects:
            if x + w > width:
                x = 0
                y += shelf + pad
                shelf = 0
            placed.append(Placed(node, face, x, y, w, h, corners))
            x += w + pad
            shelf = max(shelf, h)
        height = y + shelf
        height = max(16, int(math.ceil(height / 16.0)) * 16)

        tex = np.zeros((height, width, 4))
        for p in placed:
            pixels = paint.finish(p.box.painter(p.face)(p.face, p.w, p.h))
            assert pixels.shape[:2] == (p.h, p.w), (p.box.name, p.face, pixels.shape, (p.h, p.w))
            tex[p.y : p.y + p.h, p.x : p.x + p.w] = pixels
            # Repeat the edge into the padding so filtering never pulls in empty pixels.
            if pad:
                if p.x + p.w < width:
                    tex[p.y : p.y + p.h, p.x + p.w] = pixels[:, -1]
                if p.y + p.h < height:
                    tex[p.y + p.h, p.x : p.x + p.w] = pixels[-1, :]
                if p.x > 0 and not tex[p.y : p.y + p.h, p.x - 1, 3].any():
                    tex[p.y : p.y + p.h, p.x - 1] = pixels[:, 0]
                if p.y > 0 and not tex[p.y - 1, p.x : p.x + p.w, 3].any():
                    tex[p.y - 1, p.x : p.x + p.w] = pixels[0, :]
        self.placed = placed
        self.texture = tex

    # -- output ---------------------------------------------------------------------------

    def to_json(self) -> dict:
        assert self.texture is not None, "pack() first"
        layout: dict[int, dict[str, dict]] = {}
        for p in self.placed:
            layout.setdefault(id(p.box), {})[p.face] = {
                "offset": {"x": p.x, "y": p.y},
                "mirror": {"x": False, "y": False},
                "angle": 0,
            }
        counter = iter(range(1, 100000))

        def vec(v):
            return {"x": _num(v[0]), "y": _num(v[1]), "z": _num(v[2])}

        def encode(node: Node) -> dict:
            out = {
                "id": str(next(counter)),
                "name": node.name,
                "position": vec(node.pos),
                "orientation": {"x": _num(node.rot[0]), "y": _num(node.rot[1]), "z": _num(node.rot[2]), "w": _num(node.rot[3])},
            }
            if isinstance(node, Box):
                out["shape"] = {
                    "type": "box",
                    "offset": vec((0, 0, 0)),
                    "stretch": vec((1, 1, 1)),
                    "settings": {"isPiece": False, "size": vec(node.size)},
                    "textureLayout": layout.get(id(node), {}),
                    "unwrapMode": "custom",
                    "visible": True,
                    "doubleSided": node.double_sided,
                    "shadingMode": node.shading,
                }
            else:
                out["shape"] = {
                    "type": "none",
                    "offset": vec((0, 0, 0)),
                    "stretch": vec((0, 0, 0)),
                    "settings": {"isPiece": False},
                    "textureLayout": {},
                    "unwrapMode": "custom",
                    "visible": True,
                    "doubleSided": False,
                    "shadingMode": "flat",
                }
            out["children"] = [encode(c) for c in node.children]
            return out

        return {"nodes": [encode(n) for n in self.nodes], "format": self.fmt, "lod": "auto"}

    def save(self, model_path: Path, texture_path: Path) -> None:
        if self.texture is None:
            self.pack()
        model_path.parent.mkdir(parents=True, exist_ok=True)
        texture_path.parent.mkdir(parents=True, exist_ok=True)
        write_json(model_path, self.to_json())
        save_png(self.texture, texture_path)


def hitbox_json(boxes: list[tuple[tuple[float, float, float], tuple[float, float, float]]]) -> dict:
    """Hitbox boxes given in model units ((x0, y0, z0), (x1, y1, z1)), as block fractions."""

    def frac(p):
        return {"X": round((p[0] + 16) / 32, 4), "Y": round(p[1] / 32, 4), "Z": round((p[2] + 16) / 32, 4)}

    return {"Boxes": [{"Min": frac(lo), "Max": frac(hi)} for lo, hi in boxes]}


def _num(v: float):
    v = round(float(v), 5)
    return int(v) if v == int(v) else v


def write_json(path: Path, data: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8", newline="\n")


def save_png(pixels: np.ndarray, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    data = (np.clip(pixels, 0, 1) * 255 + 0.5).astype(np.uint8)
    Image.fromarray(data, "RGBA").save(path, optimize=True)
