"""Block and item models in Hytale's .blockymodel format, built from boxes.

Coordinates are model units: 32 to a block, x and z centred on the block, y from its floor. Each
box face is painted by a function and packed into one texture at the model's density, in texels per
unit: the format sizes a box in texels, and its stretch scales that back to units.

Face names follow the format: front is +Z, back -Z, left -X, right +X, top +Y, bottom -Y. (Left and
right are as seen by someone facing the front, and Hytale's own models leave out faces that way.)
"""

from __future__ import annotations

import json
import math
from dataclasses import dataclass, field
from pathlib import Path
from typing import Callable

import numpy as np
from PIL import Image

from . import pixel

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
        "right": [(hx, hy, hz), (hx, hy, -hz), (hx, -hy, -hz), (hx, -hy, hz)],
        "left": [(-hx, hy, -hz), (-hx, hy, hz), (-hx, -hy, hz), (-hx, -hy, -hz)],
        "top": [(-hx, hy, -hz), (hx, hy, -hz), (hx, hy, hz), (-hx, hy, hz)],
        "bottom": [(-hx, -hy, hz), (hx, -hy, hz), (hx, -hy, -hz), (-hx, -hy, -hz)],
    }
    return np.array(corners[face], dtype=float)


def texel_positions(corners: np.ndarray, w: int, h: int) -> np.ndarray:
    """Where the centre of each texel of a face lands in model space: an (h, w, 3) array."""
    tl, tr, _, bl = corners
    u = (np.arange(w) + 0.5) / w
    v = (np.arange(h) + 0.5) / h
    return tl + (tr - tl) * u[None, :, None] + (bl - tl) * v[:, None, None]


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


DENSITY = 1
"""Texels per unit: 32 to a block's side, the game's own density for blocks and props."""

# How far a box may be stretched or shrunk, in texels, to keep one of two faces that meet in a plane
# clear of the other: too little to see as a stretched texture.
NUDGE = 0.25


@dataclass
class Box(Node):
    """A textured box centred on its node's position, `size` units across."""

    size: tuple[float, float, float] = (32, 32, 32)
    paint: Painter | dict[str, Painter] | None = None
    faces: tuple[str, ...] = FACES
    shading: str = "standard"
    double_sided: bool = False
    # Scales the box's shape but not its texture: for lifting one of two coplanar faces a hair above
    # the other so they never flicker.
    stretch: tuple[float, float, float] = (1.0, 1.0, 1.0)
    # Not seen until an animation shows it.
    hidden: bool = False
    # Seen only for a moment, as a machine unfolds, and not along with what it would clash with.
    fleeting: bool = False
    # How many texels each face's picture goes on for above its top edge, for an animation to slide
    # it down by (anim.sliding). Its painters paint it all, so they can't be spatial.
    slides: int = 0

    @property
    def extent(self) -> tuple[float, float, float]:
        return tuple(s * k for s, k in zip(self.size, self.stretch))

    def texels(self, density: float) -> tuple[int, int, int]:
        """The box's size in texels at that density: at least one each way."""
        return tuple(max(1, int(round(s * density))) for s in self.size)

    def painter(self, face: str) -> Painter:
        if callable(self.paint):
            return self.paint
        assert isinstance(self.paint, dict)
        return self.paint.get(face) or self.paint["*"]


def _outward(corners: np.ndarray) -> np.ndarray:
    """The unit normal pointing out of a face given in texture order."""
    tl, tr, _, bl = corners
    n = np.cross(bl - tl, tr - tl)
    return n / np.linalg.norm(n)


def _polygon_area(poly: list[tuple[float, float]]) -> float:
    return 0.5 * sum(x1 * y2 - x2 * y1 for (x1, y1), (x2, y2) in zip(poly, poly[1:] + poly[:1]))


def _inside_any(points: np.ndarray, boxes, skip=frozenset()) -> np.ndarray:
    """Which points lie inside some box (or on the seam between two), other than the boxes named in
    `skip`."""
    inside = np.zeros(len(points), dtype=bool)
    for box, m, origin in boxes:
        if box.name in skip:
            continue
        local = (points - origin) @ m
        inside |= np.all(np.abs(local) <= np.array(box.extent) / 2 + 1e-4, axis=1)
    return inside


def _polygon_area_3d(poly: np.ndarray, normal: np.ndarray) -> float:
    total = np.zeros(3)
    for p, q in zip(poly, np.roll(poly, -1, axis=0)):
        total += np.cross(p, q)
    return abs(float(total @ normal)) / 2


def _shared_polygon(a: np.ndarray, b: np.ndarray, normal: np.ndarray) -> np.ndarray:
    """The polygon two convex faces in one plane have in common, in model space."""
    u = (a[1] - a[0]) / np.linalg.norm(a[1] - a[0])
    v = np.cross(normal, u)
    flat = lambda corners: [(float((p - a[0]) @ u), float((p - a[0]) @ v)) for p in corners]  # noqa: E731
    poly, clip = flat(a), flat(b)
    if _polygon_area(poly) < 0:
        poly = poly[::-1]
    if _polygon_area(clip) < 0:
        clip = clip[::-1]
    for (x1, y1), (x2, y2) in zip(clip, clip[1:] + clip[:1]):
        side = lambda p: (x2 - x1) * (p[1] - y1) - (y2 - y1) * (p[0] - x1)  # noqa: E731
        kept = []
        for p, q in zip(poly[-1:] + poly[:-1], poly):
            sp, sq = side(p), side(q)
            if sq >= 0:
                if sp < 0:
                    t = sp / (sp - sq)
                    kept.append((p[0] + t * (q[0] - p[0]), p[1] + t * (q[1] - p[1])))
                kept.append(q)
            elif sp >= 0:
                t = sp / (sp - sq)
                kept.append((p[0] + t * (q[0] - p[0]), p[1] + t * (q[1] - p[1])))
        poly = kept
        if len(poly) < 3:
            return np.zeros((0, 3))
    return np.array([a[0] + x * u + y * v for x, y in poly])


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
    shared: bool = False  # shows pixels painted for an earlier face
    above: int = 0  # how many rows its picture goes on for above y


class Model:
    def __init__(self, nodes: list[Node], fmt: str = "prop", density: float = DENSITY, flat_limit: int | None = pixel.FLAT_MAX):
        self.nodes = nodes
        self.fmt = fmt
        self.density = density
        self.flat_limit = flat_limit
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
                hx, hy, hz = (s / 2 for s in node.extent)
                for sx in (-hx, hx):
                    for sy in (-hy, hy):
                        for sz in (-hz, hz):
                            points.append(origin + m @ np.array([sx, sy, sz]))
        pts = np.array(points)
        return pts.min(axis=0), pts.max(axis=0)

    # -- texture --------------------------------------------------------------------------

    def pack(self, pad: int | None = None) -> None:
        """Lays every face out in one texture and paints it.

        Faces of the same size with the same painter show the same pixels, painted once: a painter
        that isn't spatial paints the same way whichever face it is given, so a gear's teeth or a
        ring's facets share one picture, and the texture stays small.
        """
        if pad is None:
            pad = max(1, int(self.density) // 2)
        rects = []
        twins: dict[tuple, list] = {}
        for node, m, origin in self._walk():
            if not isinstance(node, Box):
                continue
            for face in node.faces:
                w, h = face_size(node.texels(self.density), face)
                if w <= 0 or h <= 0:
                    continue
                corners = np.array([origin + m @ c for c in face_corners(node.extent, face)])
                painter = node.painter(face)
                if not getattr(painter, "spatial", False):
                    key = (id(painter), int(w), int(h), node.slides)
                    if key in twins:
                        twins[key].append((node, face, corners))
                        continue
                    twins[key] = []
                else:
                    assert not node.slides, f"{node.name}: what slides can't be painted by where it is"
                rects.append((node, face, int(w), int(h) + node.slides, corners))
        rects.sort(key=lambda r: (r[3], r[2]), reverse=True)

        area = sum((r[2] + pad) * (r[3] + pad) for r in rects)
        # Square, or as near as powers of two come; but no wider than the game's own, if it can be helped.
        width = 16
        while (width * width < area * 1.15 and width < 256) or width < max(r[2] for r in rects) + pad:
            width *= 2
        x = y = shelf = 0
        placed = []
        for node, face, w, h, corners in rects:
            if x + w > width:
                x = 0
                y += shelf + pad
                shelf = 0
            above = node.slides
            placed.append(Placed(node, face, x, y + above, w, h - above, corners, above=above))
            painter = node.painter(face)
            if not getattr(painter, "spatial", False):
                for twin, twin_face, twin_corners in twins.get((id(painter), w, h - above, above), ()):
                    placed.append(Placed(twin, twin_face, x, y + above, w, h - above, twin_corners, shared=True, above=above))
            x += w + pad
            shelf = max(shelf, h)
        height = y + shelf
        height = max(16, int(math.ceil(height / 16.0)) * 16)

        tex = np.zeros((height, width, 4))
        for p in placed:
            if p.shared:
                continue
            painter = p.box.painter(p.face)
            top, rows = p.y - p.above, p.h + p.above
            if getattr(painter, "spatial", False):
                # Painted from where each texel sits in the model, so patterns run on across boxes.
                pixels = np.clip(painter(p.face, p.w, p.h, texel_positions(p.corners, p.w, p.h)), 0, 1)
            else:
                pixels = np.clip(painter(p.face, p.w, rows), 0, 1)
            assert pixels.shape[:2] == (rows, p.w), (p.box.name, p.face, pixels.shape, (rows, p.w))
            if self.flat_limit:
                whole = pixel.break_flats(pixels, self.flat_limit)
                assert not p.above or np.array_equal(whole, pixels), f"{p.box.name}: a flat patch on what slides"
                pixels = whole
            tex[top : top + rows, p.x : p.x + p.w] = pixels
            # Repeat the edge into the padding so filtering never pulls in empty pixels.
            if pad:
                if p.x + p.w < width:
                    tex[top : top + rows, p.x + p.w] = pixels[:, -1]
                if top + rows < height:
                    tex[top + rows, p.x : p.x + p.w] = pixels[-1, :]
                if p.x > 0 and not tex[top : top + rows, p.x - 1, 3].any():
                    tex[top : top + rows, p.x - 1] = pixels[:, 0]
                if top > 0 and not tex[top - 1, p.x : p.x + p.w, 3].any():
                    tex[top - 1, p.x : p.x + p.w] = pixels[0, :]
        self.placed = placed
        self.texture = tex

    # -- checks ---------------------------------------------------------------------------

    def report(self, ramps) -> dict:
        """What the art rules check: colours off the given ramps, the widest flat patch on any face,
        stretched texels, and how many nodes the model has (the game takes at most 255)."""
        assert self.texture is not None, "pack() first"
        off = pixel.off_palette(self.texture, ramps)
        widest, where = 0, ""
        for p in self.placed:
            if p.shared:
                continue
            side = pixel.largest_flat(self.texture[p.y : p.y + p.h, p.x : p.x + p.w])[0]
            if side > widest:
                widest, where = side, f"{p.box.name}.{p.face}"
        stretched = []
        nodes = 0
        for node, _, _ in self._walk():
            nodes += 1
            if isinstance(node, Box):
                for e, t in zip(node.extent, node.texels(self.density)):
                    size = t / self.density
                    if abs(e - size) > max(0.02 * size, NUDGE / self.density):
                        stretched.append(node.name)
                        break
        return {"off_palette": off, "widest_flat": widest, "widest_at": where, "stretched": stretched, "nodes": nodes}

    # -- seams --------------------------------------------------------------------------

    def _boxes(self) -> list[tuple["Box", np.ndarray, np.ndarray]]:
        return [(node, m, origin) for node, m, origin in self._walk() if isinstance(node, Box)]

    def _solid(self) -> list[tuple["Box", np.ndarray, np.ndarray]]:
        """The boxes that always hide what's behind them: not those an animation shows."""
        return [placed for placed in self._boxes() if not placed[0].hidden]

    def find(self, name: str) -> Node:
        stack = list(self.nodes)
        while stack:
            node = stack.pop()
            if node.name == name:
                return node
            stack.extend(node.children)
        raise KeyError(name)

    def seams(self, poses=()) -> tuple[list[str], list[str]]:
        """Flicker spots and see-through faces, at rest and in each pose: {node name: turn}, the turn
        an animation gives a node that is unturned at rest, or (x, y, z), how far it moves it. Each
        found once, as text."""
        flicker, open_ = {}, {}
        for pose in [{}, *poses]:
            nodes = {name: self.find(name) for name in pose}
            rest = {name: node.pos for name, node in nodes.items()}
            for name, node in nodes.items():
                if len(pose[name]) == 3:
                    node.pos = tuple(a + b for a, b in zip(node.pos, pose[name]))
                    continue
                if node.rot != IDENTITY:
                    raise ValueError(f"{name} is turned at rest: a pose would replace its turn")
                node.rot = pose[name]
            try:
                for a, b, area in self.flickering():
                    flicker.setdefault((a, b), f"{a} / {b} ({area:.2f})")
                for face, share in self.open_faces():
                    open_.setdefault(face, f"{face} ({share:.0%} open)")
            finally:
                for name, node in nodes.items():
                    node.pos = rest[name]
                    if len(pose[name]) == 4:
                        node.rot = IDENTITY
        return list(flicker.values()), list(open_.values())

    def flickering(self, min_area: float = 0.05) -> list[tuple[str, str, float]]:
        """Drawn faces that lie in one plane, face the same way and overlap: the game draws both at
        the same depth, so they flicker. (face, face, area they share) for each such pair."""
        faces = []
        for node, m, origin in self._boxes():
            if node.double_sided or node.fleeting:
                continue
            for face in node.faces:
                corners = face_corners(node.extent, face) @ m.T + origin
                faces.append((f"{node.name}.{face}", corners, _outward(corners)))
        if not faces:
            return []
        boxes = self._solid()
        normals = np.array([f[2] for f in faces])
        offsets = np.array([f[2] @ f[1][0] for f in faces])
        found = []
        for i, (name, corners, n) in enumerate(faces):
            same = (normals[i + 1 :] @ n > 0.9999) & (np.abs(offsets[i + 1 :] - offsets[i]) < 0.02)
            for j in np.nonzero(same)[0] + i + 1:
                shared = _shared_polygon(corners, faces[j][1], n)
                if len(shared) < 3:
                    continue
                area = _polygon_area_3d(shared, n)
                if area <= min_area:
                    continue
                # Where another box fills the space in front of them, neither is ever seen.
                centre = shared.mean(axis=0)
                points = np.vstack([centre, centre + (shared - centre) * 0.8]) + n * 0.05
                pair = {name.rsplit(".", 1)[0], faces[j][0].rsplit(".", 1)[0]}
                if all(_inside_any(points, boxes, skip=pair)):
                    continue
                found.append((name, faces[j][0], area))
        return found

    def open_faces(self, step: float = 0.5) -> list[tuple[str, float]]:
        """Faces left out that can be seen through: a box may leave a face out only where another box
        fills the space just outside it. (face, share of it open) for each that is open."""
        boxes = self._solid()
        found = []
        for node, m, origin in self._boxes():
            if node.double_sided or node.fleeting:
                continue
            for face in FACES:
                if face in node.faces:
                    continue
                corners = face_corners(node.extent, face) @ m.T + origin
                tl, tr, _, bl = corners
                nu = max(1, int(math.ceil(np.linalg.norm(tr - tl) / step)))
                nv = max(1, int(math.ceil(np.linalg.norm(bl - tl) / step)))
                u = (np.arange(nu) + 0.5) / nu
                v = (np.arange(nv) + 0.5) / nv
                points = (tl + (tr - tl) * u[None, :, None] + (bl - tl) * v[:, None, None]).reshape(-1, 3)
                points = points + _outward(corners) * 0.05
                covered = _inside_any(points, boxes, skip={node.name})
                if not covered.all():
                    found.append((f"{node.name}.{face}", float(1 - covered.mean())))
        return found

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
                texels = node.texels(self.density)
                out["shape"] = {
                    "type": "box",
                    "offset": vec((0, 0, 0)),
                    "stretch": vec([e / t for e, t in zip(node.extent, texels)]),
                    "settings": {"isPiece": False, "size": vec(texels)},
                    "textureLayout": layout.get(id(node), {}),
                    "unwrapMode": "custom",
                    "visible": not node.hidden,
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
    v = round(float(v), 6)
    if abs(v) < 1e-4:
        return 0  # too small to see, and kept out of exponent form
    return int(v) if v == int(v) else v


def write_json(path: Path, data: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8", newline="\n")


def save_png(pixels: np.ndarray, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    data = (np.clip(pixels, 0, 1) * 255 + 0.5).astype(np.uint8)
    # The hand atlas accepts whole 32-pixel tiles. Grow right and down only so all
    # existing face offsets, including those shared with placed models, stay exact.
    if any(p.name == "Items" and p.parent.name == "Common" for p in path.parents):
        height, width = data.shape[:2]
        if height % 32 or width % 32:
            data = np.pad(data, ((0, -height % 32), (0, -width % 32), (0, 0)))
    Image.fromarray(data, "RGBA").save(path, optimize=True)
